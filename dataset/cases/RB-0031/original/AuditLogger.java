package com.acme.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AuditLogger {
    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);

    public void passwordResetRequested(long userId) {
        log.info("Password reset requested userId={}", userId);
    }
}
