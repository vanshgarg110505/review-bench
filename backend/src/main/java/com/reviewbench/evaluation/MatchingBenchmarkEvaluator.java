package com.reviewbench.evaluation;

import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.GroundTruth;
import com.reviewbench.common.model.ReviewResult;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MatchingBenchmarkEvaluator implements BenchmarkEvaluator {

    private final FindingMatcher matcher;

    public MatchingBenchmarkEvaluator(MatcherConfig config) {
        this.matcher = new FindingMatcher(config);
    }

    @Override
    public EvaluationOutcome evaluate(ReviewResult result, GroundTruth truth) {
        List<Finding> provided = result.findings();
        List<Finding> expected = truth.findings();
        FindingMatcher.MatchOutcome m = matcher.match(provided, expected);

        List<EvaluationOutcome.Match> matched = new ArrayList<>();
        Set<Integer> matchedTruth = new HashSet<>();
        for (FindingMatcher.Pair p : m.matches()) {
            matched.add(new EvaluationOutcome.Match(provided.get(p.providerIndex()), expected.get(p.truthIndex()), p.truthIndex(), p.score()));
            matchedTruth.add(p.truthIndex());
        }

        List<Finding> falsePositives = new ArrayList<>();
        List<Finding> duplicates = new ArrayList<>();
        for (int idx : m.unmatchedProvider()) {
            Finding f = provided.get(idx);
            boolean repeatsMatchedDefect = matchedTruth.stream()
                    .anyMatch(t -> matcher.candidateScore(f, expected.get(t)) >= 0);
            (repeatsMatchedDefect ? duplicates : falsePositives).add(f);
        }

        List<Finding> missed = m.unmatchedTruth().stream().map(expected::get).toList();
        return new EvaluationOutcome(truth.caseKey(), truth.isClean(), List.copyOf(matched),
                List.copyOf(falsePositives), List.copyOf(duplicates), missed, provided.size());
    }
}
