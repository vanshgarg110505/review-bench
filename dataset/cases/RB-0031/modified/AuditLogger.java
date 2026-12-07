package com.acme.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AuditLogger {
    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);

    public void passwordResetRequested(long userId, String email) {
        log.info("Password reset requested userId={} email={}", userId, maskEmail(email));
    }

    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
