package com.reviewbench.evaluation;

import com.reviewbench.common.model.GroundTruth;
import com.reviewbench.common.model.ReviewResult;

public interface BenchmarkEvaluator {

    EvaluationOutcome evaluate(ReviewResult result, GroundTruth groundTruth);
}
