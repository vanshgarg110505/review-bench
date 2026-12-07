package com.reviewbench.metrics;

import java.util.List;

/**
 * Spread of one metric across repeated runs of the same configuration. Undefined (null) values are excluded and
 * counted in {@code n}. The standard deviation is the sample (n-1) estimate and is null for fewer than two values:
 * one observation says nothing about variability.
 */
public record RepeatStats(int n, Double mean, Double stdDev, Double min, Double max) {

    public static RepeatStats of(List<Double> values) {
        List<Double> defined = values.stream().filter(v -> v != null && !v.isNaN()).toList();
        int n = defined.size();
        if (n == 0) {
            return new RepeatStats(0, null, null, null, null);
        }
        double mean = defined.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        Double sd = null;
        if (n >= 2) {
            double ss = defined.stream().mapToDouble(v -> (v - mean) * (v - mean)).sum();
            sd = Math.sqrt(ss / (n - 1));
        }
        return new RepeatStats(n, mean, sd,
                defined.stream().mapToDouble(Double::doubleValue).min().orElseThrow(),
                defined.stream().mapToDouble(Double::doubleValue).max().orElseThrow());
    }
}
