package com.reviewbench.common.model;

/** A single reported or expected issue in the common, normalized format. */
public record Finding(
        String filePath,
        int lineStart,
        int lineEnd,
        BugCategory category,
        Severity severity,
        String message,
        String rootCause,
        String suggestion) {

    public Finding {
        if (lineEnd < lineStart) {
            lineEnd = lineStart;
        }
    }
}
