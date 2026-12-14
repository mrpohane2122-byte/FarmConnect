package com.farmconnect.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GoogleIdentityTokenVerifier {
    private final JwtDecoder decoder;
    private final String clientId;

    public GoogleIdentityTokenVerifier(
            JwtDecoder googleJwtDecoder,
            @Value("${farmconnect.google.client-id:}") String clientId) {
        this.decoder = googleJwtDecoder;
        this.clientId = clientId;
    }

    public GoogleIdentity verify(String credential) {
        if (clientId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Google sign-in is not configured");
        }

        Jwt googleToken;
        try {
            googleToken = decoder.decode(credential);
        } catch (JwtException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google credential is invalid");
        }

        String issuer = googleToken.getIssuer() == null ? "" : googleToken.getIssuer().toString();
        boolean trustedIssuer = issuer.equals("https://accounts.google.com")
                || issuer.equals("accounts.google.com");
        if (!trustedIssuer
                || !googleToken.getAudience().contains(clientId)
                || !Boolean.TRUE.equals(googleToken.getClaim("email_verified"))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google credential is not valid for this application");
        }

        String subject = googleToken.getSubject();
        String email = googleToken.getClaimAsString("email");
        if (subject == null || subject.isBlank() || email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google account is missing required identity claims");
        }
        String name = googleToken.getClaimAsString("name");
        return new GoogleIdentity(subject, email, name == null || name.isBlank() ? email : name);
    }

    public record GoogleIdentity(String subject, String email, String name) {
    }
}
