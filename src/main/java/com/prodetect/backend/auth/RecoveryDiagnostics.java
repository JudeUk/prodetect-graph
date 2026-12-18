package com.prodetect.backend.auth;

import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.springframework.mail.MailSendException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

final class RecoveryDiagnostics {
    static final String PREFIX = "[SUPER_ADMIN_RECOVERY] ";

    private RecoveryDiagnostics() {}

    static void logTransactionCompletion(Logger logger, String operation) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            logger.warn("{}{} transaction completion unavailable: no synchronized transaction.",
                    PREFIX, operation);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    logger.info("{}{} transaction committed.", PREFIX, operation);
                } else if (status == STATUS_ROLLED_BACK) {
                    logger.error("{}{} transaction rolled back.", PREFIX, operation);
                } else {
                    logger.warn("{}{} transaction completion status unknown.", PREFIX, operation);
                }
            }
        });
    }

    static String knownValue(String value, Set<String> allowed) {
        return value == null ? "<unset>" : allowed.contains(value) ? value : "<unexpected>";
    }

    static String invitationId(String id) {
        if (id == null) {
            return "<unset>";
        }
        try {
            return java.util.UUID.fromString(id).toString();
        } catch (IllegalArgumentException exception) {
            return "<non-UUID>";
        }
    }

    static Throwable sanitized(Throwable failure) {
        return sanitized(failure, new IdentityHashMap<>());
    }

    private static Throwable sanitized(Throwable failure, Map<Throwable, Throwable> seen) {
        Throwable existing = seen.get(failure);
        if (existing != null) {
            return null;
        }
        Throwable safe = new SanitizedException(failure.getClass().getName());
        seen.put(failure, safe);
        safe.setStackTrace(failure.getStackTrace());
        if (failure.getCause() != null) {
            Throwable cause = sanitized(failure.getCause(), seen);
            if (cause != null) {
                safe.initCause(cause);
            }
        }
        for (Throwable suppressed : failure.getSuppressed()) {
            addNested(safe, suppressed, seen);
        }
        if (failure instanceof MessagingException mailFailure && mailFailure.getNextException() != null) {
            addNested(safe, mailFailure.getNextException(), seen);
        }
        if (failure instanceof MailSendException mailFailure) {
            for (Exception nested : mailFailure.getFailedMessages().values()) {
                addNested(safe, nested, seen);
            }
        }
        return safe;
    }

    private static void addNested(Throwable parent, Throwable nested, Map<Throwable, Throwable> seen) {
        if (nested == null) {
            return;
        }
        Throwable safe = sanitized(nested, seen);
        if (safe != null) {
            parent.addSuppressed(safe);
        }
    }

    private static final class SanitizedException extends RuntimeException {
        private final String originalType;

        private SanitizedException(String originalType) {
            super("Original exception type: " + originalType + " [message redacted]");
            this.originalType = originalType;
        }

        @Override
        public String toString() {
            return originalType + ": [message redacted]";
        }
    }
}
