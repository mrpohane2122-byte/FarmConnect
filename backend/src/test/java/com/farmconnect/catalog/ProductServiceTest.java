package com.farmconnect.catalog;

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
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductServiceTest {
    @Test
    void farmerWithoutFarmSeesEmptyInventoryWithoutCreatingFarm() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        FarmerProfileRepository farmers = mock(FarmerProfileRepository.class);
        ProductService service = new ProductService(jdbc, farmers);
        UserAccount user = new UserAccount(
                "Farmer", "farmer@example.test", "hash", null, AuthProvider.LOCAL,
                UserRole.FARMER, AccountStatus.ACTIVE, "555-0100", null, null, null);
        UUID userId = UUID.randomUUID();
        ReflectionTestUtils.setField(user, "id", userId);
        FarmerProfile profile = new FarmerProfile(
                userId, "encrypted", "1234", null, "Farm", "Farm Road",
                "Village", "District", "State", "123456", BigDecimal.ONE, "Tomatoes");
        profile.setApprovalStatus("ACTIVE");
        when(farmers.findByUserId(userId)).thenReturn(Optional.of(profile));

        assertTrue(service.farmerProducts(user).isEmpty());

        verify(jdbc).query(anyString(), ArgumentMatchers.<ResultSetExtractor<UUID>>any(), eq(profile.getId()));
        verify(jdbc, never()).queryForObject(anyString(), eq(UUID.class), any(Object[].class));
    }
}
