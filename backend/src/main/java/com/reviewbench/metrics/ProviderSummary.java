package com.reviewbench.metrics;

import java.util.OptionalDouble;

/**
 * Aggregate, objectively measured results for one provider in one run. Optional values are empty when
 * undefined (zero denominator, or not applicable such as cost for a synthetic provider).
 */
public record ProviderSummary(
        String providerName,
        boolean synthetic,
        ConfusionCounts counts,
        OptionalDouble precision,
        OptionalDouble recall,
        OptionalDouble f1,
        OptionalDouble falsePositiveRate,
        OptionalDouble severityWeightedRecall,
        OptionalDouble criticalDetectionRate,
        OptionalDouble duplicateRate,
        OptionalDouble averageLatencyMs,
        OptionalDouble failureRate,
        OptionalDouble costPerReview,
        OptionalDouble costPerTruePositive,
        OptionalDouble actionabilityAll,
        OptionalDouble actionabilityTruePositives,
        long totalExecutions,
        long failedExecutions,
        long skippedExecutions) {
}
