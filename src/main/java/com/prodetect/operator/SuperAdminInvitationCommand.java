package com.prodetect.operator;

import com.prodetect.backend.auth.AuditService;
import com.prodetect.backend.auth.InvitationService;
import com.prodetect.backend.auth.PasswordEncoderConfig;
import com.prodetect.backend.auth.SmtpEmailService;
import com.prodetect.backend.auth.SuperAdminInvitationReissuer;
import com.prodetect.backend.auth.UserAccount;
import com.prodetect.backend.auth.UserAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.neo4j.repository.config.EnableNeo4jRepositories;

@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EntityScan(basePackageClasses = UserAccount.class)
@EnableNeo4jRepositories(basePackageClasses = UserAccountRepository.class)
@Import({AuditService.class, InvitationService.class, PasswordEncoderConfig.class,
        SmtpEmailService.class, SuperAdminInvitationReissuer.class})
public class SuperAdminInvitationCommand {
    private static final Logger LOGGER = LoggerFactory.getLogger(SuperAdminInvitationCommand.class);

    public static void run() {
        String email = System.getenv("SUPER_ADMIN_EMAIL");
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("SUPER_ADMIN_EMAIL is required.");
        }
        // This context has no HTTP server and does not run the regular bootstrap runner.
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(SuperAdminInvitationCommand.class)
                .web(WebApplicationType.NONE).run()) {
            String userId = context.getBean(SuperAdminInvitationReissuer.class).reissue(email);
            LOGGER.info("Super Admin invitation reissued by operator for user ID {}.", userId);
        }
    }
}
