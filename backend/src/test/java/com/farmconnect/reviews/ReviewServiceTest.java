package com.farmconnect.reviews;

import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.AuthProvider;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ReviewServiceTest {
    @Test
    void reviewRequiresDeliveredOrderFromFarm() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ReviewService service = new ReviewService(jdbc, mock(FarmerProfileRepository.class));
        UserAccount consumer = new UserAccount(
                "Customer", "customer@example.test", "hash", null, AuthProvider.LOCAL,
                UserRole.CONSUMER, AccountStatus.ACTIVE, null, null, null, null);
        UUID userId = UUID.randomUUID();
        UUID farmId = UUID.randomUUID();
        ReflectionTestUtils.setField(consumer, "id", userId);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(userId), eq(farmId))).thenReturn(0);

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(consumer, new ReviewService.ReviewRequest(farmId, 5, "Fresh produce")));

        assertEquals(409, error.getStatusCode().value());
        verify(jdbc).queryForObject(anyString(), eq(Integer.class), eq(userId), eq(farmId));
        verifyNoMoreInteractions(jdbc);
    }
}
