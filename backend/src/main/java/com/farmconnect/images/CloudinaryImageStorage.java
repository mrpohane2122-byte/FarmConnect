package com.farmconnect.images;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import com.cloudinary.utils.ObjectUtils;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;
import java.util.List;
import java.util.UUID;

@Component
public class CloudinaryImageStorage implements ImageStorage {
    private final Cloudinary cloudinary;

    public CloudinaryImageStorage(Cloudinary cloudinary) {
        this.cloudinary = cloudinary;
    }

    @Override
    public StoredImage upload(byte[] bytes, String folder, int width, int height) {
        try {
            Transformation transformation = new Transformation()
                    .width(width)
                    .height(height)
                    .crop("limit")
                    .fetchFormat("auto")
                    .quality("auto");
            Map<?, ?> result = cloudinary.uploader().upload(bytes, ObjectUtils.asMap(
                    "folder", folder,
                    "public_id", UUID.randomUUID().toString(),
                    "resource_type", "image",
                    "overwrite", false,
                    "invalidate", true,
                    "eager", List.of(transformation)));
            String publicId = (String) result.get("public_id");
            String secureUrl = cloudinary.url()
                    .transformation(transformation)
                    .secure(true)
                    .generate(publicId);
            if (publicId == null || publicId.isBlank() || secureUrl == null || secureUrl.isBlank()) {
                throw new IllegalStateException("Cloudinary returned an incomplete upload result");
            }
            return new StoredImage(publicId, secureUrl);
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException("Cloudinary upload failed", exception);
        }
    }

    @Override
    public void delete(String publicId) {
        try {
            cloudinary.uploader().destroy(publicId, ObjectUtils.asMap("invalidate", true));
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException("Cloudinary deletion failed", exception);
        }
    }
}
