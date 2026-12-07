package com.reviewbench.common.error;

/** Thrown by providers for any failure; the executor records it and continues. */
public class ProviderException extends RuntimeException {

    public enum Kind { UNAVAILABLE, ERROR, MALFORMED, NOT_ANALYZED }

    private final Kind kind;

    public ProviderException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public ProviderException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
