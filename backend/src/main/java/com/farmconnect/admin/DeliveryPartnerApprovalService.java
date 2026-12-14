package com.farmconnect.admin;

import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserAccountRepository;
import com.farmconnect.user.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
public class DeliveryPartnerApprovalService {
    private final UserAccountRepository users;

    public DeliveryPartnerApprovalService(UserAccountRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<DeliveryPartnerApplication> pendingApplications() {
        return users.findAllByRoleAndStatusOrderByNameAsc(UserRole.DELIVERY_PARTNER, AccountStatus.PENDING_APPROVAL)
                .stream()
                .map(this::toApplication)
                .toList();
    }

    @Transactional
    public DeliveryPartnerApplication approve(UUID id) {
        UserAccount partner = users.findById(id)
                .filter(user -> user.getRole() == UserRole.DELIVERY_PARTNER
                        && user.getStatus() == AccountStatus.PENDING_APPROVAL)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pending delivery partner not found"));
        partner.setStatus(AccountStatus.ACTIVE);
        return toApplication(partner);
    }

    private DeliveryPartnerApplication toApplication(UserAccount partner) {
        return new DeliveryPartnerApplication(
                partner.getId(), partner.getName(), partner.getEmail(), partner.getPhone());
    }

    public record DeliveryPartnerApplication(UUID id, String name, String email, String phone) {
    }
}
