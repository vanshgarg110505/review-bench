package com.reviewbench.common.model;

public enum Severity {
    LOW(1), MEDIUM(2), HIGH(4), CRITICAL(8);

    private final int weight;

    Severity(int weight) {
        this.weight = weight;
    }

    public int weight() {
        return weight;
    }

    /** Distance on the ordinal scale, used for severity-closeness in matching. */
    public int distanceTo(Severity other) {
        return Math.abs(ordinal() - other.ordinal());
    }
}
