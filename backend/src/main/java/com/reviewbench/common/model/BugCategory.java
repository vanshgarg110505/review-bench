package com.reviewbench.common.model;

import java.util.Locale;

/** Fixed taxonomy shared by ground truth and normalized provider findings. */
public enum BugCategory {
    NULL_POINTER,
    SQL_INJECTION,
    BROKEN_AUTHORIZATION,
    INSECURE_INPUT_VALIDATION,
    RESOURCE_LEAK,
    RACE_CONDITION,
    EXCEPTION_HANDLING,
    PERFORMANCE,
    MEMORY_LEAK,
    BUSINESS_LOGIC,
    EDGE_CASE,
    SENSITIVE_LOGGING,
    INSECURE_DESERIALIZATION,
    OTHER;

    public static BugCategory parseOrOther(String raw) {
        if (raw == null || raw.isBlank()) {
            return OTHER;
        }
        String key = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        for (BugCategory c : values()) {
            if (c.name().equals(key)) {
                return c;
            }
        }
        return OTHER;
    }
}
