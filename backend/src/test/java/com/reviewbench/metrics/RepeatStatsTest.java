package com.reviewbench.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class RepeatStatsTest {

    @Test
    void computesMeanSampleStdDevMinMax() {
        var s = RepeatStats.of(List.of(0.5, 0.7, 0.9));
        assertThat(s.n()).isEqualTo(3);
        assertThat(s.mean()).isCloseTo(0.7, within(1e-12));
        assertThat(s.stdDev()).as("sample (n-1) standard deviation").isCloseTo(0.2, within(1e-12));
        assertThat(s.min()).isEqualTo(0.5);
        assertThat(s.max()).isEqualTo(0.9);
    }

    @Test
    void singleObservationHasNoSpread() {
        var s = RepeatStats.of(List.of(0.4));
        assertThat(s.n()).isEqualTo(1);
        assertThat(s.mean()).isEqualTo(0.4);
        assertThat(s.stdDev()).as("one value cannot indicate variability").isNull();
    }

    @Test
    void identicalValuesHaveZeroSpread() {
        assertThat(RepeatStats.of(List.of(0.5, 0.5, 0.5)).stdDev()).isZero();
    }

    @Test
    void undefinedValuesAreExcludedNotTreatedAsZero() {
        var s = RepeatStats.of(Arrays.asList(0.6, null, 0.8, Double.NaN));
        assertThat(s.n()).isEqualTo(2);
        assertThat(s.mean()).isCloseTo(0.7, within(1e-12));
    }

    @Test
    void allUndefinedOrEmptyYieldsNothing() {
        for (var s : List.of(RepeatStats.of(List.of()), RepeatStats.of(Arrays.asList(null, null)))) {
            assertThat(s.n()).isZero();
            assertThat(s.mean()).isNull();
            assertThat(s.stdDev()).isNull();
            assertThat(s.min()).isNull();
            assertThat(s.max()).isNull();
        }
    }
}
