package com.farmconnect.images;

import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.UUID;

@Service
public class ImageUploadService {
    private static final Logger LOGGER = LoggerFactory.getLogger(ImageUploadService.class);
    private static final int MAX_GALLERY_IMAGES = 10;

    private final JdbcTemplate jdbc;
    private final FarmerProfileRepository farmers;
    private final ImageStorage storage;
    private final ImageValidator validator;
    private final UploadRateLimiter rateLimiter;
    private final TransactionTemplate transactions;

    public ImageUploadService(
            JdbcTemplate jdbc,
            FarmerProfileRepository farmers,
            ImageStorage storage,
            ImageValidator validator,
            UploadRateLimiter rateLimiter,
            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.farmers = farmers;
        this.storage = storage;
        this.validator = validator;
        this.rateLimiter = rateLimiter;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public ImageResponse uploadProductImage(UserAccount user, UUID productId, MultipartFile file) {
        UUID farmId = requireOwnedProduct(user, productId);
        byte[] bytes = validateAndRateLimit(user, file);
        ImageStorage.StoredImage uploaded = upload(bytes, "farmconnect/products", 1200, 1200);
        try {
            storeProductImage(productId, farmId, uploaded);
        } catch (RuntimeException exception) {
            cleanupFailedUpload(uploaded.publicId(), exception);
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "The image could not be saved. Please try again.");
        }
        return new ImageResponse(findAssetId(productId, "PRODUCT"), uploaded.secureUrl());
    }

    public void deleteProductImage(UserAccount user, UUID productId, UUID imageId) {
        UUID farmId = requireOwnedProduct(user, productId);
        deleteProductAsset(productId, farmId, imageId);
    }

    public ImageResponse uploadFarmCover(UserAccount user, MultipartFile file) {
        UUID farmId = requireOwnedFarm(user);
        byte[] bytes = validateAndRateLimit(user, file);
        ImageStorage.StoredImage uploaded = upload(bytes, "farmconnect/farms/covers", 1600, 900);
        try {
            storeFarmCover(farmId, uploaded);
        } catch (RuntimeException exception) {
            cleanupFailedUpload(uploaded.publicId(), exception);
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "The cover image could not be saved. Please try again.");
        }
        return new ImageResponse(findAssetId(farmId, "FARM_COVER"), uploaded.secureUrl());
    }

    public void deleteFarmCover(UserAccount user, UUID imageId) {
        UUID farmId = requireOwnedFarm(user);
        deleteFarmCoverAsset(farmId, imageId);
    }

    public ImageResponse uploadFarmGallery(UserAccount user, MultipartFile file) {
        UUID farmId = requireOwnedFarm(user);
        byte[] bytes = validateAndRateLimit(user, file);
        AtomicReference<ImageStorage.StoredImage> uploaded = new AtomicReference<>();
        try {
            transactions.executeWithoutResult(status -> {
                jdbc.queryForObject(
                        "SELECT id FROM farms WHERE id = ? FOR UPDATE",
                        UUID.class,
                        farmId);
                int count = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM image_assets WHERE farm_id = ? AND image_type = 'FARM_GALLERY'",
                        Integer.class,
                        farmId);
                if (count >= MAX_GALLERY_IMAGES) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST, "A farm can have at most 10 gallery images");
                }
                uploaded.set(upload(bytes, "farmconnect/farms/gallery", 1200, 900));
                storeGalleryImage(farmId, uploaded.get());
            });
        } catch (RuntimeException exception) {
            if (exception instanceof ResponseStatusException) {
                throw exception;
            }
            if (uploaded.get() != null) {
                cleanupFailedUpload(uploaded.get().publicId(), exception);
            }
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "The gallery image could not be saved. Please try again.");
        }
        return new ImageResponse(
                findGalleryAssetId(farmId, uploaded.get().secureUrl()),
                uploaded.get().secureUrl());
    }

    public void deleteFarmGallery(UserAccount user, UUID imageId) {
        UUID farmId = requireOwnedFarm(user);
        deleteGalleryAsset(farmId, imageId);
    }

    public FarmImagesResponse farmImagesFor(UserAccount user) {
        FarmerProfile profile = requireActiveFarmer(user);
        UUID farmId = findFarmId(profile);
        if (farmId == null) {
            return new FarmImagesResponse(null, List.of());
        }
        ImageResponse cover = jdbc.query("""
                SELECT id, secure_url FROM image_assets
                WHERE farm_id = ? AND image_type = 'FARM_COVER'
                """, result -> result.next()
                ? new ImageResponse(result.getObject("id", UUID.class), result.getString("secure_url"))
                : null, farmId);
        List<ImageResponse> gallery = jdbc.query("""
                SELECT id, secure_url FROM image_assets
                WHERE farm_id = ? AND image_type = 'FARM_GALLERY'
                ORDER BY display_order, uploaded_at
                """, (result, row) -> new ImageResponse(
                result.getObject("id", UUID.class), result.getString("secure_url")), farmId);
        return new FarmImagesResponse(cover, gallery);
    }

    protected void storeProductImage(
            UUID productId, UUID farmId, ImageStorage.StoredImage uploaded) {
        transactions.executeWithoutResult(status -> {
            Asset old = findAsset(productId, "PRODUCT");
            if (old == null) {
                jdbc.update("""
                        INSERT INTO image_assets
                            (product_id, image_type, cloudinary_public_id, secure_url, display_order)
                        VALUES (?, 'PRODUCT', ?, ?, 0)
                        """, productId, uploaded.publicId(), uploaded.secureUrl());
            } else {
                jdbc.update("""
                        UPDATE image_assets
                        SET cloudinary_public_id = ?, secure_url = ?, uploaded_at = CURRENT_TIMESTAMP
                        WHERE id = ?
                        """, uploaded.publicId(), uploaded.secureUrl(), old.id());
            }
            int updated = jdbc.update(
                    "UPDATE products SET image_url = ? WHERE id = ? AND farm_id = ?",
                    uploaded.secureUrl(), productId, farmId);
            if (updated != 1) {
                throw new IllegalStateException("Product image database update failed");
            }
            if (old != null) {
                deleteAfterCommit(old.publicId());
            }
        });
    }

    protected void deleteProductAsset(UUID productId, UUID farmId, UUID imageId) {
        transactions.executeWithoutResult(status -> {
            Asset asset = findAsset(productId, "PRODUCT");
            if (asset == null && imageId == null) {
                int updated = jdbc.update(
                        "UPDATE products SET image_url = NULL WHERE id = ? AND farm_id = ?",
                        productId, farmId);
                if (updated != 1) {
                    throw new IllegalStateException("Legacy product image deletion failed");
                }
                return;
            }
            if (asset == null || (imageId != null && !asset.id().equals(imageId))) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product image not found");
            }
            jdbc.update("DELETE FROM image_assets WHERE id = ?", asset.id());
            int updated = jdbc.update(
                    "UPDATE products SET image_url = NULL WHERE id = ? AND farm_id = ?",
                    productId, farmId);
            if (updated != 1) {
                throw new IllegalStateException("Product image database deletion failed");
            }
            deleteAfterCommit(asset.publicId());
        });
    }

    protected void storeFarmCover(UUID farmId, ImageStorage.StoredImage uploaded) {
        transactions.executeWithoutResult(status -> {
            Asset old = findAsset(farmId, "FARM_COVER");
            if (old == null) {
                jdbc.update("""
                        INSERT INTO image_assets
                            (farm_id, image_type, cloudinary_public_id, secure_url, display_order)
                        VALUES (?, 'FARM_COVER', ?, ?, 0)
                        """, farmId, uploaded.publicId(), uploaded.secureUrl());
            } else {
                jdbc.update("""
                        UPDATE image_assets
                        SET cloudinary_public_id = ?, secure_url = ?, uploaded_at = CURRENT_TIMESTAMP
                        WHERE id = ?
                        """, uploaded.publicId(), uploaded.secureUrl(), old.id());
            }
            int updated = jdbc.update(
                    "UPDATE farms SET farm_image = ? WHERE id = ?", uploaded.secureUrl(), farmId);
            if (updated != 1) {
                throw new IllegalStateException("Farm cover database update failed");
            }
            if (old != null) {
                deleteAfterCommit(old.publicId());
            }
        });
    }

    protected void deleteFarmCoverAsset(UUID farmId, UUID imageId) {
        transactions.executeWithoutResult(status -> {
            Asset asset = findAsset(farmId, "FARM_COVER");
            if (asset == null && imageId == null) {
                int updated = jdbc.update("UPDATE farms SET farm_image = NULL WHERE id = ?", farmId);
                if (updated != 1) {
                    throw new IllegalStateException("Legacy farm cover deletion failed");
                }
                return;
            }
            if (asset == null || (imageId != null && !asset.id().equals(imageId))) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Farm cover image not found");
            }
            jdbc.update("DELETE FROM image_assets WHERE id = ?", asset.id());
            int updated = jdbc.update("UPDATE farms SET farm_image = NULL WHERE id = ?", farmId);
            if (updated != 1) {
                throw new IllegalStateException("Farm cover database deletion failed");
            }
            deleteAfterCommit(asset.publicId());
        });
    }

    protected void storeGalleryImage(UUID farmId, ImageStorage.StoredImage uploaded) {
        transactions.executeWithoutResult(status -> {
            Integer order = jdbc.queryForObject("""
                    SELECT COALESCE(MAX(display_order), -1) + 1
                    FROM image_assets WHERE farm_id = ? AND image_type = 'FARM_GALLERY'
                    """, Integer.class, farmId);
            jdbc.update("""
                    INSERT INTO image_assets
                        (farm_id, image_type, cloudinary_public_id, secure_url, display_order)
                    VALUES (?, 'FARM_GALLERY', ?, ?, ?)
                    """, farmId, uploaded.publicId(), uploaded.secureUrl(), order);
        });
    }

    protected void deleteGalleryAsset(UUID farmId, UUID imageId) {
        transactions.executeWithoutResult(status -> {
            Asset asset = jdbc.query("""
                    SELECT id, cloudinary_public_id FROM image_assets
                    WHERE id = ? AND farm_id = ? AND image_type = 'FARM_GALLERY'
                    """, result -> result.next()
                    ? new Asset(result.getObject("id", UUID.class), result.getString("cloudinary_public_id"))
                    : null, imageId, farmId);
            if (asset == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Gallery image not found");
            }
            jdbc.update("DELETE FROM image_assets WHERE id = ?", asset.id());
            deleteAfterCommit(asset.publicId());
        });
    }

    private byte[] validateAndRateLimit(UserAccount user, MultipartFile file) {
        try {
            rateLimiter.check(user.getId());
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, exception.getMessage());
        }
        try {
            return validator.validate(file);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    private ImageStorage.StoredImage upload(byte[] bytes, String folder, int width, int height) {
        try {
            return storage.upload(bytes, folder, width, height);
        } catch (RuntimeException exception) {
            LOGGER.error("Cloudinary upload failed", exception);
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "Image upload failed. Please try again.");
        }
    }

    private void cleanupFailedUpload(String publicId, RuntimeException databaseFailure) {
        LOGGER.error("Database image save failed; deleting newly uploaded Cloudinary image", databaseFailure);
        try {
            storage.delete(publicId);
        } catch (RuntimeException cleanupFailure) {
            LOGGER.error("Failed to clean up Cloudinary image {}", publicId, cleanupFailure);
        }
    }

    private UUID requireOwnedProduct(UserAccount user, UUID productId) {
        UUID farmId = requireOwnedFarm(user);
        UUID productFarmId = jdbc.query("""
                SELECT farm_id FROM products WHERE id = ?
                """, result -> result.next() ? result.getObject("farm_id", UUID.class) : null, productId);
        if (productFarmId == null || !productFarmId.equals(farmId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }
        return farmId;
    }

    private UUID requireOwnedFarm(UserAccount user) {
        FarmerProfile profile = requireActiveFarmer(user);
        UUID farmId = findFarmId(profile);
        if (farmId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Farm not found");
        }
        return farmId;
    }

    private FarmerProfile requireActiveFarmer(UserAccount user) {
        if (user.getRole() != UserRole.FARMER || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An active farmer account is required");
        }
        FarmerProfile profile = farmers.findByUserId(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer profile not found"));
        if (!"ACTIVE".equals(profile.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer approval is required");
        }
        return profile;
    }

    private UUID findFarmId(FarmerProfile profile) {
        return jdbc.query("""
                SELECT id FROM farms WHERE farmer_id = ? ORDER BY created_at LIMIT 1
                """, result -> result.next() ? result.getObject("id", UUID.class) : null, profile.getId());
    }

    private Asset findAsset(UUID referenceId, String type) {
        String column = type.equals("PRODUCT") ? "product_id" : "farm_id";
        return jdbc.query("""
                SELECT id, cloudinary_public_id FROM image_assets
                WHERE %s = ? AND image_type = ?
                """.formatted(column), result -> result.next()
                ? new Asset(result.getObject("id", UUID.class), result.getString("cloudinary_public_id"))
                : null, referenceId, type);
    }

    private UUID findAssetId(UUID referenceId, String type) {
        String column = type.equals("PRODUCT") ? "product_id" : "farm_id";
        return jdbc.queryForObject("""
                SELECT id FROM image_assets WHERE %s = ? AND image_type = ?
                """.formatted(column), UUID.class, referenceId, type);
    }

    private UUID findGalleryAssetId(UUID farmId, String secureUrl) {
        return jdbc.queryForObject("""
                SELECT id FROM image_assets
                WHERE farm_id = ? AND image_type = 'FARM_GALLERY' AND secure_url = ?
                """, UUID.class, farmId, secureUrl);
    }

    private void deleteAfterCommit(String publicId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    storage.delete(publicId);
                } catch (RuntimeException exception) {
                    LOGGER.error("Cloudinary cleanup failed for {}", publicId, exception);
                }
            }
        });
    }

    public record ImageResponse(UUID id, String url) {
    }

    public record FarmImagesResponse(ImageResponse cover, List<ImageResponse> gallery) {
    }

    private record Asset(UUID id, String publicId) {
    }
}
