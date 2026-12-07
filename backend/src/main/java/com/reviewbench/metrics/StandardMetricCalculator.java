package com.reviewbench.metrics;

import java.util.OptionalDouble;
import org.springframework.stereotype.Component;

@Component
public class StandardMetricCalculator implements MetricCalculator {

    @Override
    public OptionalDouble calculatePrecision(ConfusionCounts c) {
        return ratio(c.tp(), c.tp() + c.fp());
    }

    @Override
    public OptionalDouble calculateRecall(ConfusionCounts c) {
        return ratio(c.tp(), c.tp() + c.fn());
    }

    @Override
    public OptionalDouble calculateF1Score(ConfusionCounts c) {
        // F1 = 2TP / (2TP + FP + FN), algebraically the harmonic mean of precision and recall.
        return ratio(2.0 * c.tp(), 2.0 * c.tp() + c.fp() + c.fn());
    }

    @Override
    public OptionalDouble calculateFalsePositiveRate(ConfusionCounts c) {
        return ratio(c.cleanCasesFlagged(), c.cleanCases());
    }

    @Override
    public OptionalDouble calculateFalseNegativeRate(ConfusionCounts c) {
        return ratio(c.fn(), (double) c.tp() + c.fn());
    }

    static OptionalDouble ratio(double numerator, double denominator) {
        return denominator == 0 ? OptionalDouble.empty() : OptionalDouble.of(numerator / denominator);
    }
}
