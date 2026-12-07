package com.reviewbench.execution;

public enum ExecutionStatus {
    OK,
    TIMEOUT,
    ERROR,
    UNAVAILABLE,
    MALFORMED,
    /** The tool could not analyze this input (e.g. does not compile standalone). A failure, never a clean pass. */
    NOT_ANALYZED,
    /** Provider does not support the case's language; recorded, not scored. */
    SKIPPED;

    public boolean isFailure() {
        return this != OK && this != SKIPPED;
    }
}
