package com.prodetect.backend.auth;

import com.prodetect.operator.SuperAdminInvitationCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "PRODETECT_RECOVERY_TEST_DISPOSABLE_DB", matches = "true")
@SpringBootTest(classes = {SuperAdminInvitationCommand.class, SuperAdminRecoveryConcurrencyTest.Config.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.mail.host=localhost", "app.email.from=test@example.test",
                "app.base-url=https://frontend.example.test"})
class SuperAdminRecoveryConcurrencyTest {
    @TestConfiguration(proxyBeanMethods = false)
    @Import({SuperAdminInvitationRecovery.class, InvitationRecoveryAttemptService.class})
    static class Config {}

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.neo4j.uri", () -> required("PRODETECT_TEST_NEO4J_URI"));
        registry.add("spring.neo4j.authentication.username", () -> required("PRODETECT_TEST_NEO4J_USERNAME"));
        registry.add("spring.neo4j.authentication.password", () -> required("PRODETECT_TEST_NEO4J_PASSWORD"));
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required for the disposable database test.");
        }
        return value;
    }

    @Autowired Neo4jClient neo4j;
    @Autowired UserAccountRepository users;
    @Autowired InvitationTokenRepository tokens;
    @Autowired InvitationRecoveryAttemptRepository attempts;
    @Autowired SuperAdminInvitationRecovery recovery;
    @MockitoBean EmailService mail;

    @Test
    void simultaneousStartupAttemptsSendOnlyOneReplacement() throws Exception {
        assertFalse(users.existsByRole("PRODETECT_SUPER_ADMIN"),
                "Use a fresh disposable Neo4j database with no Super Admin.");
        neo4j.query("""
                CREATE CONSTRAINT prodetect_bootstrap_lock IF NOT EXISTS
                FOR (lock:BootstrapLock) REQUIRE lock.name IS UNIQUE
                """).run();
        UserAccount user = new UserAccount();
        user.setId(UUID.randomUUID().toString());
        user.setEmail("recovery-test@example.test");
        user.setFirstName("Test");
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("INVITED");
        users.save(user);
        InvitationToken expired = new InvitationToken();
        expired.setId(UUID.randomUUID().toString());
        expired.setUserId(user.getId());
        expired.setTokenHash("old-hash");
        expired.setExpiresAt(Instant.now().minusSeconds(3600));
        expired.setCreatedAt(Instant.now().minusSeconds(7200));
        tokens.save(expired);

        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                recovery.recover(user.getEmail());
                return null;
            });
            var second = executor.submit(() -> {
                start.await();
                recovery.recover(user.getEmail());
                return null;
            });
            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        }

        verify(mail, times(1)).sendInvitation(eq(user.getEmail()), any(), any());
        assertEquals(2, tokens.findAllByUserId(user.getId()).size());
        assertEquals("EXPIRED", tokens.findById(expired.getId()).orElseThrow().getStatus());
        assertTrue(attempts.findFirstByScopeOrderByAttemptedAtDesc("initial-super-admin").isPresent());
    }
}
