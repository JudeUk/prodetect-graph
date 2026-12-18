package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Component;

@Component
public class BootstrapService implements ApplicationRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(BootstrapService.class);

    private final Neo4jClient neo4jClient;
    private final SuperAdminBootstrap bootstrap;
    private final SuperAdminInvitationRecovery recovery;
    private final boolean enabled;
    private final boolean recoveryEnabled;
    private final String email;

    public BootstrapService(
            Neo4jClient neo4jClient,
            SuperAdminBootstrap bootstrap,
            SuperAdminInvitationRecovery recovery,
            @Value("${SUPER_ADMIN_BOOTSTRAP_ENABLED:false}") boolean enabled,
            @Value("${SUPER_ADMIN_INVITATION_RECOVERY_ENABLED:false}") boolean recoveryEnabled,
            @Value("${SUPER_ADMIN_EMAIL:}") String email
    ) {
        this.neo4jClient = neo4jClient;
        this.bootstrap = bootstrap;
        this.recovery = recovery;
        this.enabled = enabled;
        this.recoveryEnabled = recoveryEnabled;
        this.email = email;
    }

    @Override
    public void run(ApplicationArguments args) {
        LOGGER.info("{}Startup processing begins: bootstrapEnabled={}, recoveryEnabled={}.",
                RecoveryDiagnostics.PREFIX, enabled, recoveryEnabled);
        try {
            runBootstrapAndRecovery();
        } catch (RuntimeException failure) {
            LOGGER.error("{}Startup processing failed ({}); exception details redacted.",
                    RecoveryDiagnostics.PREFIX, failure.getClass().getName(), RecoveryDiagnostics.sanitized(failure));
            throw failure;
        }
    }

    private void runBootstrapAndRecovery() {
        if (!enabled) {
            LOGGER.warn("{}Bootstrap skipped: SUPER_ADMIN_BOOTSTRAP_ENABLED is false.", RecoveryDiagnostics.PREFIX);
        }
        if (!recoveryEnabled) {
            LOGGER.warn("{}Recovery skipped: SUPER_ADMIN_INVITATION_RECOVERY_ENABLED is false.",
                    RecoveryDiagnostics.PREFIX);
        }
        if (!enabled && !recoveryEnabled) {
            LOGGER.info("{}Startup processing completed: both features disabled.", RecoveryDiagnostics.PREFIX);
            return;
        }
        LOGGER.info("{}Ensuring bootstrap lock constraint.", RecoveryDiagnostics.PREFIX);
        neo4jClient.query("""
                CREATE CONSTRAINT prodetect_bootstrap_lock IF NOT EXISTS
                FOR (lock:BootstrapLock) REQUIRE lock.name IS UNIQUE
                """).run();
        LOGGER.info("{}Bootstrap lock constraint verified.", RecoveryDiagnostics.PREFIX);
        if (enabled) {
            LOGGER.info("{}Initial bootstrap invoked.", RecoveryDiagnostics.PREFIX);
            bootstrap.initialize(email);
            LOGGER.info("{}Initial bootstrap returned.", RecoveryDiagnostics.PREFIX);
        }
        if (recoveryEnabled) {
            LOGGER.info("{}Recovery invoked.", RecoveryDiagnostics.PREFIX);
            recovery.recover(email);
            LOGGER.info("{}Recovery returned.", RecoveryDiagnostics.PREFIX);
        }
        LOGGER.info("{}Startup processing completed.", RecoveryDiagnostics.PREFIX);
    }
}
