package com.reviewbench.evaluation;

/**
 * Weights and thresholds for the finding matcher. Persisted with every run so results are reproducible.
 * File path is a hard gate, not a weighted component.
 */
public record MatcherConfig(
        double categoryWeight,
        double lineWeight,
        double textWeight,
        double severityWeight,
        int lineTolerance,
        double minScore) {

    public MatcherConfig {
        double sum = categoryWeight + lineWeight + textWeight + severityWeight;
        if (Math.abs(sum - 1.0) > 1e-9) {
            throw new IllegalArgumentException("Matcher weights must sum to 1.0, got " + sum);
        }
        if (lineTolerance < 0 || minScore < 0 || minScore > 1) {
            throw new IllegalArgumentException("Invalid matcher tolerance/threshold");
        }
    }

    public static MatcherConfig defaults() {
        return new MatcherConfig(0.30, 0.30, 0.25, 0.15, 5, 0.50);
    }
}
