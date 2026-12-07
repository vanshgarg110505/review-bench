package com.reviewbench.evaluation;

import com.reviewbench.common.model.Finding;
import java.util.List;

/**
 * Per-case result. {@code matched} are true positives (provider finding paired with the defect it found),
 * {@code falsePositives} are unmatched provider findings that do not duplicate a matched defect,
 * {@code duplicates} are extra findings repeating an already-matched defect (reported separately,
 * not counted as false positives), and {@code missed} are false negatives.
 */
public record EvaluationOutcome(
        String caseKey,
        boolean cleanCase,
        List<Match> matched,
        List<Finding> falsePositives,
        List<Finding> duplicates,
        List<Finding> missed,
        int totalProviderFindings) {

    public record Match(Finding provided, Finding expected, int truthIndex, double score) {}

    public int tp() {
        return matched.size();
    }

    public int fp() {
        return falsePositives.size();
    }

    public int fn() {
        return missed.size();
    }

    /** A clean case is flagged when the provider reports anything at all on it. */
    public boolean cleanCaseFlagged() {
        return cleanCase && totalProviderFindings > 0;
    }
}
