package com.reviewbench.metrics;

/**
 * Finding-level counts (tp, fp, fn) plus case-level negative-opportunity counts.
 * A negative opportunity is one clean benchmark case; it is a true negative when
 * the provider reported nothing on it, and contributes to the false-positive rate otherwise.
 */
public record ConfusionCounts(long tp, long fp, long fn, long cleanCases, long cleanCasesFlagged) {

    public static final ConfusionCounts ZERO = new ConfusionCounts(0, 0, 0, 0, 0);

    public ConfusionCounts {
        if (tp < 0 || fp < 0 || fn < 0 || cleanCases < 0 || cleanCasesFlagged < 0
                || cleanCasesFlagged > cleanCases) {
            throw new IllegalArgumentException("Invalid confusion counts");
        }
    }

    public long trueNegatives() {
        return cleanCases - cleanCasesFlagged;
    }

    public ConfusionCounts plus(ConfusionCounts o) {
        return new ConfusionCounts(tp + o.tp, fp + o.fp, fn + o.fn,
                cleanCases + o.cleanCases, cleanCasesFlagged + o.cleanCasesFlagged);
    }
}
