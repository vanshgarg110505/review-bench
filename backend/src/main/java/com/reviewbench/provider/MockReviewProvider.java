package com.reviewbench.provider;

import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ProviderCapabilities;
import com.reviewbench.common.model.ReviewResult;
import java.util.List;
import java.util.Set;

/** Deterministic provider replaying a {@link MockScenario}. Always flagged synthetic. */
public class MockReviewProvider implements CodeReviewProvider {

    private final String name;
    private final MockScenario scenario;

    public MockReviewProvider(String name, MockScenario scenario) {
        this.name = name;
        this.scenario = scenario;
    }

    @Override
    public String getProviderName() {
        return name;
    }

    @Override
    public ReviewResult review(CodeChange change) {
        if (scenario.latencyMs() > 0) {
            try {
                Thread.sleep(scenario.latencyMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new com.reviewbench.common.error.ProviderException(
                        com.reviewbench.common.error.ProviderException.Kind.ERROR, "Interrupted", e);
            }
        }
        return new ReviewResult(scenario.findingsByCase().getOrDefault(change.caseKey(), List.of()),
                null, null, 0.0, "mock-scenario:" + scenario.name());
    }

    @Override
    public ProviderCapabilities getCapabilities() {
        return new ProviderCapabilities(Set.of(), true, false, false, "mock-" + scenario.name());
    }
}
