package com.farmconnect.images;

import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.AuthProvider;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserRole;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImageUploadServiceTest {
    @Test
    void uploadsAndPersistsAProductImage() {
        ImageUploadService service = serviceWithMocks();
        UserAccount user = activeFarmer();
        UUID farmId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        JdbcTemplate jdbc = (JdbcTemplate) ReflectionTestUtils.getField(service, "jdbc");
        ImageStorage storage = (ImageStorage) ReflectionTestUtils.getField(service, "storage");
        FarmerProfileRepository farmers =
                (FarmerProfileRepository) ReflectionTestUtils.getField(service, "farmers");
        FarmerProfile profile = farmerProfile(user.getId());
        when(farmers.findByUserId(user.getId())).thenReturn(Optional.of(profile));
        when(jdbc.query(anyString(), ArgumentMatchers.<ResultSetExtractor<Object>>any(), any(Object[].class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    if (sql.contains("FROM farms")) return farmId;
                    if (sql.contains("FROM products")) return farmId;
                    return null;
                });
        when(jdbc.queryForObject(anyString(), ArgumentMatchers.<Class<UUID>>any(), any(Object[].class)))
                .thenReturn(imageId);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(storage.upload(any(byte[].class), anyString(), any(Integer.class), any(Integer.class)))
                .thenReturn(new ImageStorage.StoredImage("farmconnect/products/test", "https://res.cloudinary.test/image"));

        ImageUploadService.ImageResponse response = service.uploadProductImage(
                user, productId, new MockMultipartFile("file", "farm.png", "image/png", new byte[]{1}));

        assertEquals(imageId, response.id());
        assertEquals("https://res.cloudinary.test/image", response.url());
        verify(storage).upload(any(byte[].class), anyString(), any(Integer.class), any(Integer.class));
    }

    @Test
    void rejectsAConsumerUpload() {
        ImageUploadService service = serviceWithMocks();
        UserAccount consumer = new UserAccount(
                "Consumer", "consumer@example.test", "hash", null, AuthProvider.LOCAL,
                UserRole.CONSUMER, AccountStatus.ACTIVE, null, null, null, null);

        assertThrows(ResponseStatusException.class, () -> service.uploadProductImage(
                consumer, UUID.randomUUID(),
                new MockMultipartFile("file", "farm.png", "image/png", new byte[]{1})));
    }

    @Test
    void rejectsGalleryUploadAtTheAtomicLimit() {
        ImageUploadService service = serviceWithMocks();
        UserAccount user = activeFarmer();
        UUID farmId = UUID.randomUUID();
        JdbcTemplate jdbc = (JdbcTemplate) ReflectionTestUtils.getField(service, "jdbc");
        FarmerProfileRepository farmers =
                (FarmerProfileRepository) ReflectionTestUtils.getField(service, "farmers");
        FarmerProfile profile = farmerProfile(user.getId());
        when(farmers.findByUserId(user.getId())).thenReturn(Optional.of(profile));
        when(jdbc.query(anyString(), ArgumentMatchers.<ResultSetExtractor<Object>>any(), any(Object[].class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    if (sql.contains("FROM farms")) return farmId;
                    return null;
                });
        when(jdbc.queryForObject(
                "SELECT id FROM farms WHERE id = ? FOR UPDATE",
                UUID.class,
                farmId)).thenReturn(farmId);
        when(jdbc.queryForObject(
                "SELECT COUNT(*) FROM image_assets WHERE farm_id = ? AND image_type = 'FARM_GALLERY'",
                Integer.class,
                farmId)).thenReturn(10);

        assertThrows(ResponseStatusException.class, () -> service.uploadFarmGallery(
                user,
                new MockMultipartFile("file", "farm.png", "image/png", new byte[]{1})));
    }

    private ImageUploadService serviceWithMocks() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        FarmerProfileRepository farmers = mock(FarmerProfileRepository.class);
        ImageStorage storage = mock(ImageStorage.class);
        ImageValidator validator = mock(ImageValidator.class);
        UploadRateLimiter rateLimiter = mock(UploadRateLimiter.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(validator.validate(any())).thenReturn(new byte[]{1});
        ImageUploadService service = new ImageUploadService(
                jdbc, farmers, storage, validator, rateLimiter, transactionManager);
        ReflectionTestUtils.setField(service, "jdbc", jdbc);
        return service;
    }

    private UserAccount activeFarmer() {
        UserAccount user = new UserAccount(
                "Farmer", "farmer@example.test", "hash", null, AuthProvider.LOCAL,
                UserRole.FARMER, AccountStatus.ACTIVE, null, null, null, null);
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }

    private FarmerProfile farmerProfile(UUID userId) {
        FarmerProfile profile = new FarmerProfile(
                userId, "encrypted", "1234", null, "Farm", "Road",
                "Village", "District", "State", "123456", BigDecimal.ONE, "Tomatoes");
        profile.setApprovalStatus("ACTIVE");
        ReflectionTestUtils.setField(profile, "id", UUID.randomUUID());
        return profile;
    }
}
