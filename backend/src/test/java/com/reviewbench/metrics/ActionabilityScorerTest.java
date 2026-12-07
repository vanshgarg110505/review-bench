package com.reviewbench.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.Severity;
import org.junit.jupiter.api.Test;

class ActionabilityScorerTest {

    private static Finding f(int start, int end, String message, String root, String suggestion) {
        return new Finding("A.java", start, end, BugCategory.SQL_INJECTION, Severity.HIGH, message, root, suggestion);
    }

    private static final Finding TRUTH = f(10, 12, "truth", null, null);

    private static final String RICH_MESSAGE = "The query passed to executeQuery is built by concatenating the name parameter";
    private static final String RICH_ROOT = "User input flows into the SQL text without parameter binding";
    private static final String RICH_FIX = "Use a PreparedStatement and bind the name parameter";

    @Test
    void completeFindingOnTheDefectScoresOne() {
        var s = ActionabilityScorer.forTruePositive(f(11, 11, RICH_MESSAGE, RICH_ROOT, RICH_FIX), TRUTH);
        assertThat(s.specificity()).isEqualTo(1.0);
        assertThat(s.location()).isEqualTo(1.0);
        assertThat(s.explanation()).isEqualTo(1.0);
        assertThat(s.remediation()).isEqualTo(1.0);
        assertThat(s.total()).isEqualTo(1.0);
    }

    @Test
    void bareFindingScoresLowEvenWhenItsLocationIsRight() {
        var s = ActionabilityScorer.forTruePositive(f(11, 11, "Bad query", null, null), TRUTH);
        assertThat(s.specificity()).isZero();
        assertThat(s.explanation()).isZero();
        assertThat(s.remediation()).isZero();
        assertThat(s.location()).isEqualTo(1.0);
        assertThat(s.total()).isEqualTo(0.25);
    }

    @Test
    void locationDecaysWithDistanceAndIsZeroBeyondTolerance() {
        assertThat(ActionabilityScorer.location(f(12, 12, "m", null, null), TRUTH)).isEqualTo(1.0);
        assertThat(ActionabilityScorer.location(f(15, 15, "m", null, null), TRUTH)).isCloseTo(1.0 - 3.0 / 6, within(1e-12));
        assertThat(ActionabilityScorer.location(f(18, 18, "m", null, null), TRUTH)).isZero();
    }

    @Test
    void falsePositiveCanNeverScoreOnLocation() {
        var s = ActionabilityScorer.forFalsePositive(f(11, 11, RICH_MESSAGE, RICH_ROOT, RICH_FIX));
        assertThat(s.location()).isZero();
        assertThat(s.total()).isEqualTo(0.75);
    }

    @Test
    void genericBoilerplateIsNotSpecific() {
        assertThat(ActionabilityScorer.specificity(f(1, 1, "Consider improving this code for better readability overall", null, null))).isZero();
        assertThat(ActionabilityScorer.specificity(f(1, 1, "This loop does a lot of work on every single request here", null, null))).isEqualTo(0.5);
        assertThat(ActionabilityScorer.specificity(f(1, 1, "Calling `getName()` on a value that may be absent here", null, null))).isEqualTo(1.0);
    }

    @Test
    void remediationTiers() {
        assertThat(ActionabilityScorer.remediation(f(1, 1, "m", null, null))).isZero();
        assertThat(ActionabilityScorer.remediation(f(1, 1, "m", null, "  "))).isZero();
        assertThat(ActionabilityScorer.remediation(f(1, 1, "m", null, "Fix it"))).isEqualTo(0.25);
        assertThat(ActionabilityScorer.remediation(f(1, 1, "m", null, "This needs to be different somehow"))).isEqualTo(0.5);
        assertThat(ActionabilityScorer.remediation(f(1, 1, "m", null, "Replace the string with a bound parameter"))).isEqualTo(1.0);
    }

    @Test
    void explanationTiers() {
        assertThat(ActionabilityScorer.explanation(f(1, 1, "short", null, null))).isZero();
        assertThat(ActionabilityScorer.explanation(f(1, 1, "one two three four five six seven eight nine ten eleven twelve", null, null)))
                .isEqualTo(0.5);
        assertThat(ActionabilityScorer.explanation(f(1, 1, "short", "because input is trusted blindly", null))).isEqualTo(1.0);
    }

    @Test
    void nullTextFieldsDoNotThrow() {
        var s = ActionabilityScorer.forFalsePositive(new Finding("A.java", 1, 1, BugCategory.OTHER, null, null, null, null));
        assertThat(s.total()).isZero();
    }
}
