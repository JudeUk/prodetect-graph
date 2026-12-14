package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class BootstrapService implements ApplicationRunner {

    private final UserAccountRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;
    private final String firstName;
    private final String lastName;

    public BootstrapService(
            UserAccountRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${PRODETECT_BOOTSTRAP_SUPER_ADMIN_EMAIL:}") String email,
            @Value("${PRODETECT_BOOTSTRAP_SUPER_ADMIN_PASSWORD:}") String password,
            @Value("${PRODETECT_BOOTSTRAP_SUPER_ADMIN_FIRST_NAME:ProDetect}") String firstName,
            @Value("${PRODETECT_BOOTSTRAP_SUPER_ADMIN_LAST_NAME:Admin}") String lastName
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.email = email;
        this.password = password;
        this.firstName = firstName;
        this.lastName = lastName;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean hasEmail = !email.isBlank();
        boolean hasPassword = !password.isBlank();
        if (hasEmail != hasPassword) {
            throw new IllegalStateException(
                    "Bootstrap super admin email and password must be set together."
            );
        }
        if (!hasEmail) {
            return;
        }
        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            return;
        }
        Instant now = Instant.now();
        UserAccount user = new UserAccount();
        user.setId(UUID.randomUUID().toString());
        user.setFirstName(firstName.trim());
        user.setLastName(lastName.trim());
        user.setEmail(normalizedEmail);
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("ACTIVE");
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setActivatedAt(now);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userRepository.save(user);
    }
}
