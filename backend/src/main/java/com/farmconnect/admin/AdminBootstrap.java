package com.farmconnect.admin;

import com.farmconnect.auth.EmailVerificationService;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.AuthProvider;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserAccountRepository;
import com.farmconnect.user.UserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class AdminBootstrap implements ApplicationRunner {
    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerification;
    private final String email;
    private final String password;

    public AdminBootstrap(
            UserAccountRepository users,
            PasswordEncoder passwordEncoder,
            EmailVerificationService emailVerification,
            @Value("${farmconnect.bootstrap-admin.email:}") String email,
            @Value("${farmconnect.bootstrap-admin.password:}") String password) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.emailVerification = emailVerification;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(email) && !StringUtils.hasText(password)) {
            return;
        }
        if (!StringUtils.hasText(email)
                || password.length() < 16
                || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("Configure an admin email and a 16-72 byte admin password");
        }
        if (!users.existsByEmailIgnoreCase(email)) {
            users.save(new UserAccount(
                    "FarmConnect Admin",
                    email.trim().toLowerCase(),
                    passwordEncoder.encode(password),
                    null,
                    AuthProvider.LOCAL,
                    UserRole.ADMIN,
                    AccountStatus.ACTIVE,
                    null,
                    null,
                    null,
                    null,
                    false));
        }
        users.findByEmailIgnoreCase(email)
                .filter(user -> !user.isEmailVerified())
                .ifPresent(emailVerification::sendVerification);
    }
}
