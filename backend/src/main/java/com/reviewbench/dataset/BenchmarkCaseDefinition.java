package com.reviewbench.dataset;

import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.GroundTruth;
import com.reviewbench.common.model.Severity;
import java.util.List;

/** One benchmark case as loaded from dataset/cases/{id}/. Line numbers refer to the modified file. */
public record BenchmarkCaseDefinition(
        String id,
        String language,
        BugCategory category,
        Severity severity,
        boolean clean,
        String description,
        String filePath,
        String originalCode,
        String modifiedCode,
        String gitDiff,
        String explanation,
        String remediation,
        List<ExpectedFinding> expectedFindings,
        String verifiedBy,
        String verifiedAt) {

    public record ExpectedFinding(
            int lineStart,
            int lineEnd,
            BugCategory category,
            Severity severity,
            String message,
            String rootCause,
            String remediation) {
    }

    /** What providers see: never includes ground truth, category, severity or description of the bug. */
    public CodeChange toCodeChange() {
        return new CodeChange(id, language, filePath, originalCode, modifiedCode, gitDiff);
    }

    public GroundTruth toGroundTruth() {
        List<Finding> findings = expectedFindings.stream()
                .map(e -> new Finding(filePath, e.lineStart(), e.lineEnd(), e.category(), e.severity(),
                        e.message(), e.rootCause(), e.remediation()))
                .toList();
        return new GroundTruth(id, findings);
    }
}
