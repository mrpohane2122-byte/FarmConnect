package com.farmconnect.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    Optional<RefreshToken> findByTokenHashAndRevokedAtIsNull(String tokenHash);

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RefreshToken r
               set r.revokedAt = :consumedAt
             where r.tokenHash = :tokenHash
               and r.revokedAt is null
               and r.expiresAt > :consumedAt
            """)
    int consumeIfValid(
            @Param("tokenHash") String tokenHash,
            @Param("consumedAt") Instant consumedAt);

    List<RefreshToken> findAllByUserIdAndRevokedAtIsNull(UUID userId);
}
