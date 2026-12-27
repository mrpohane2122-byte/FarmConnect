package com.farmconnect.auth;

import com.farmconnect.user.UserRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final PasswordResetEmailService passwordResetEmail;
    private final EmailVerificationService emailVerification;

    public AuthController(
            AuthService authService,
            PasswordResetEmailService passwordResetEmail,
            EmailVerificationService emailVerification) {
        this.authService = authService;
        this.passwordResetEmail = passwordResetEmail;
        this.emailVerification = emailVerification;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        emailVerification.requestVerification(request.email());
        return response;
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/google")
    public AuthResponse google(@Valid @RequestBody GoogleLoginRequest request) {
        return authService.googleLogin(request);
    }

    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody LogoutRequest request) {
        authService.logout(request.refreshToken());
    }

    @PostMapping("/forgot-password")
    public ForgotPasswordResponse forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        AuthService.PasswordResetRequest resetRequest =
                authService.forgotPassword(request.email());
        if (resetRequest.resetToken() != null) {
            boolean sent = passwordResetEmail.sendResetLink(
                    resetRequest.email(), resetRequest.resetToken());
            if (!sent) {
                authService.invalidatePasswordResetToken(resetRequest.resetToken());
            }
        }
        return new ForgotPasswordResponse(
                "If an account exists for that email, a password reset link has been sent.");
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        String email = authService.resetPassword(request.token(), request.password());
        if (!passwordResetEmail.sendPasswordChangedConfirmation(email)) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Your password was changed, but we couldn't send the confirmation email. Contact FarmConnect support.");
        }
    }

    @PostMapping("/email-verification/request")
    public ForgotPasswordResponse requestEmailVerification(
            @Valid @RequestBody ForgotPasswordRequest request) {
        emailVerification.requestVerification(request.email());
        return new ForgotPasswordResponse(
                "If the account needs verification, a verification link has been sent.");
    }

    @PostMapping("/email-verification/verify")
    public EmailVerificationResponse verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request) {
        EmailVerificationService.VerificationResult result = emailVerification.verify(request.token());
        return new EmailVerificationResponse(
                "Your email has been verified.", result.role(), result.status());
    }

    public record RegisterRequest(
            @Size(max = 120) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 10, max = 72) String password,
            @Size(max = 30) String phone,
            @NotNull UserRole role,
            @Valid ConsumerDetails consumer,
            @Valid FarmerDetails farmer) {
    }

    public record ConsumerDetails(
            @NotBlank @Size(max = 240) String address,
            @NotBlank @Size(max = 120) String city,
            @NotBlank @Size(max = 16) String pincode) {
    }

    public record FarmerDetails(
            @NotBlank @Size(max = 160) String farmName,
            @NotBlank @Size(max = 500) String farmAddress,
            @NotBlank @Size(max = 120) String village,
            @NotBlank @Size(max = 120) String district,
            @NotBlank @Size(max = 120) String state,
            @NotBlank @Size(max = 16) String pincode,
            @NotNull @Positive BigDecimal farmSize,
            @NotBlank @Size(max = 1000) String primaryCrops,
            @NotBlank @Pattern(regexp = "\\d{12}", message = "must be exactly 12 digits") String aadhaarNumber,
            @Size(max = 120) String farmLicense) {
    }

    public record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 72) String password) {
    }

    public record GoogleLoginRequest(
            @NotBlank String credential,
            UserRole role,
            String phone,
            @Valid ConsumerDetails consumer,
            @Valid FarmerDetails farmer) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    public record LogoutRequest(@NotBlank String refreshToken) {
    }

    public record ForgotPasswordRequest(
            @NotBlank @Email @Size(max = 254) String email) {
    }

    public record ForgotPasswordResponse(String message) {
    }

    public record ResetPasswordRequest(
            @NotBlank String token,
            @NotBlank @Size(min = 10, max = 72) String password) {
    }

    public record VerifyEmailRequest(@NotBlank String token) {
    }

    public record EmailVerificationResponse(String message, String role, String status) {
    }

    public record AuthResponse(
            String token,
            String refreshToken,
            String role,
            String status,
            String name,
            boolean emailVerified) {
    }
}
