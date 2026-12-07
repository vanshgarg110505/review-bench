package com.reviewbench.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class StandardMetricCalculatorTest {

    private final StandardMetricCalculator calc = new StandardMetricCalculator();

    @Test
    void computesPrecisionRecallF1() {
        ConfusionCounts c = new ConfusionCounts(6, 2, 4, 0, 0);
        assertThat(calc.calculatePrecision(c).getAsDouble()).isEqualTo(0.75);
        assertThat(calc.calculateRecall(c).getAsDouble()).isEqualTo(0.6);
        double p = 0.75;
        double r = 0.6;
        assertThat(calc.calculateF1Score(c).getAsDouble()).isCloseTo(2 * p * r / (p + r), org.assertj.core.data.Offset.offset(1e-12));
        assertThat(calc.calculateFalseNegativeRate(c).getAsDouble()).isCloseTo(0.4, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void zeroFindingsAndZeroTruthIsUndefinedNotZero() {
        ConfusionCounts c = ConfusionCounts.ZERO;
        assertThat(calc.calculatePrecision(c)).isEmpty();
        assertThat(calc.calculateRecall(c)).isEmpty();
        assertThat(calc.calculateF1Score(c)).isEmpty();
        assertThat(calc.calculateFalsePositiveRate(c)).isEmpty();
        assertThat(calc.calculateFalseNegativeRate(c)).isEmpty();
    }

    @Test
    void providerReportingNothingHasUndefinedPrecisionButZeroRecall() {
        ConfusionCounts c = new ConfusionCounts(0, 0, 5, 0, 0);
        assertThat(calc.calculatePrecision(c)).isEmpty();
        assertThat(calc.calculateRecall(c).getAsDouble()).isZero();
        assertThat(calc.calculateF1Score(c).getAsDouble()).isZero();
    }

    @Test
    void noGroundTruthDefectsMeansRecallUndefined() {
        ConfusionCounts c = new ConfusionCounts(0, 3, 0, 2, 1);
        assertThat(calc.calculateRecall(c)).isEmpty();
        assertThat(calc.calculatePrecision(c).getAsDouble()).isZero();
    }

    @Test
    void falsePositiveRateIsCaseLevelOverCleanCases() {
        ConfusionCounts c = new ConfusionCounts(0, 3, 0, 8, 2);
        assertThat(calc.calculateFalsePositiveRate(c).getAsDouble()).isEqualTo(0.25);
        assertThat(c.trueNegatives()).isEqualTo(6);
    }

    @Test
    void rejectsInvalidCounts() {
        assertThatThrownBy(() -> new ConfusionCounts(-1, 0, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConfusionCounts(0, 0, 0, 1, 2)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void countsAddUp() {
        ConfusionCounts sum = new ConfusionCounts(1, 2, 3, 4, 1).plus(new ConfusionCounts(1, 1, 1, 1, 1));
        assertThat(sum).isEqualTo(new ConfusionCounts(2, 3, 4, 5, 2));
    }
}
