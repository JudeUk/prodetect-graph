package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Component;

@Component
public class BootstrapService implements ApplicationRunner {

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
        if (!enabled && !recoveryEnabled) {
            return;
        }
        neo4jClient.query("""
                CREATE CONSTRAINT prodetect_bootstrap_lock IF NOT EXISTS
                FOR (lock:BootstrapLock) REQUIRE lock.name IS UNIQUE
                """).run();
        if (enabled) {
            bootstrap.initialize(email);
        }
        if (recoveryEnabled) {
            recovery.recover(email);
        }
    }
}
