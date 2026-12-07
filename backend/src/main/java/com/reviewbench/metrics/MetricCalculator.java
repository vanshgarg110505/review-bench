package com.reviewbench.metrics;

import java.util.OptionalDouble;

/** All ratios return empty when the denominator is zero, so "undefined" is never reported as 0. */
public interface MetricCalculator {

    OptionalDouble calculatePrecision(ConfusionCounts c);

    OptionalDouble calculateRecall(ConfusionCounts c);

    OptionalDouble calculateF1Score(ConfusionCounts c);

    /** Case-level: clean cases flagged / clean cases. */
    OptionalDouble calculateFalsePositiveRate(ConfusionCounts c);

    /** FN / (TP + FN) = 1 - recall. */
    OptionalDouble calculateFalseNegativeRate(ConfusionCounts c);
}
