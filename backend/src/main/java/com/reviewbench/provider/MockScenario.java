package com.reviewbench.provider;

import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.GroundTruth;
import com.reviewbench.common.model.Severity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Canned findings per case key. Everything produced from a scenario is SYNTHETIC test data used to
 * exercise the pipeline; it says nothing about any real provider.
 */
public record MockScenario(String name, Map<String, List<Finding>> findingsByCase, long latencyMs) {

    public MockScenario {
        findingsByCase = Map.copyOf(findingsByCase);
    }

    /**
     * Derives a scenario from ground truth with seeded randomness: each defect is reported with probability
     * {@code recall}, each case additionally gets a spurious finding with probability {@code noiseRate}.
     * Same seed + same inputs always yields the same scenario.
     */
    public static MockScenario fromGroundTruth(String name, List<GroundTruth> truths, double recall,
                                               double noiseRate, long seed, long latencyMs) {
        Random rnd = new Random(seed);
        Map<String, List<Finding>> out = new HashMap<>();
        for (GroundTruth gt : truths) {
            List<Finding> list = new ArrayList<>();
            for (Finding f : gt.findings()) {
                if (rnd.nextDouble() < recall) {
                    list.add(f);
                }
            }
            if (rnd.nextDouble() < noiseRate) {
                String path = gt.findings().isEmpty() ? "unknown" : gt.findings().get(0).filePath();
                list.add(new Finding(path, 1 + rnd.nextInt(5), 1 + rnd.nextInt(5), BugCategory.OTHER, Severity.LOW,
                        "Consider renaming this variable for readability", null, null));
            }
            out.put(gt.caseKey(), list);
        }
        return new MockScenario(name, out, latencyMs);
    }
}
