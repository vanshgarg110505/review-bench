package com.reviewbench.execution;

import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.evaluation.EvaluationOutcome;

/** One provider call on one case. {@code outcome} is null unless the status is OK. */
public record CaseExecution(
        String caseKey,
        String providerName,
        int repeatIndex,
        ExecutionStatus status,
        long latencyMs,
        String errorMessage,
        ReviewResult result,
        EvaluationOutcome outcome) {
}
