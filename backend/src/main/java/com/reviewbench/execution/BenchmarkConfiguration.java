package com.reviewbench.execution;

import com.reviewbench.evaluation.MatcherConfig;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Everything needed to reproduce a run, besides the dataset content itself (identified by name/version/hash).
 * Empty filters mean "all".
 */
public record BenchmarkConfiguration(
        List<String> providers,
        Set<String> categories,
        Set<String> languages,
        Set<String> caseIds,
        int repeats,
        int parallelism,
        Duration timeout,
        MatcherConfig matcher) {

    public BenchmarkConfiguration {
        if (providers == null || providers.isEmpty()) {
            throw new IllegalArgumentException("At least one provider is required");
        }
        providers = List.copyOf(providers);
        categories = categories == null ? Set.of() : Set.copyOf(categories);
        languages = languages == null ? Set.of() : Set.copyOf(languages);
        caseIds = caseIds == null ? Set.of() : Set.copyOf(caseIds);
        if (repeats < 1 || repeats > 20) {
            throw new IllegalArgumentException("repeats must be between 1 and 20");
        }
        if (parallelism < 1 || parallelism > 32) {
            throw new IllegalArgumentException("parallelism must be between 1 and 32");
        }
        if (timeout == null || timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofMinutes(30)) > 0) {
            throw new IllegalArgumentException("timeout must be between 1ms and 30 minutes");
        }
        matcher = matcher == null ? MatcherConfig.defaults() : matcher;
    }

    public static BenchmarkConfiguration of(List<String> providers) {
        return new BenchmarkConfiguration(providers, null, null, null, 1, 4, Duration.ofSeconds(60), null);
    }
}
