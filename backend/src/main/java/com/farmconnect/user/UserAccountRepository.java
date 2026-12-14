package com.farmconnect.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {
    Optional<UserAccount> findByEmailIgnoreCase(String email);

    Optional<UserAccount> findByGoogleId(String googleId);

    boolean existsByEmailIgnoreCase(String email);

    List<UserAccount> findAllByRoleAndStatusOrderByNameAsc(UserRole role, AccountStatus status);
}
