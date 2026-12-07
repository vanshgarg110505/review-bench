package com.reviewbench.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ProviderCapabilities;
import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.common.model.Severity;
import com.reviewbench.dataset.BenchmarkCaseDefinition;
import com.reviewbench.dataset.BenchmarkCaseDefinition.ExpectedFinding;
import com.reviewbench.dataset.DatasetLoader.DatasetMeta;
import com.reviewbench.dataset.DatasetLoader.LoadedDataset;
import com.reviewbench.metrics.ProviderSummary;
import com.reviewbench.metrics.StandardMetricCalculator;
import com.reviewbench.provider.CodeReviewProvider;
import com.reviewbench.provider.MockReviewProvider;
import com.reviewbench.provider.MockScenario;
import com.reviewbench.provider.ProviderRegistry;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class ParallelBenchmarkExecutorTest {

    private static BenchmarkCaseDefinition buggy(String id, String lang) {
        return new BenchmarkCaseDefinition(id, lang, BugCategory.SQL_INJECTION, Severity.CRITICAL, false, "d",
                "src/A.java", "old", "new", "diff", "e", "r",
                List.of(new ExpectedFinding(10, 11, BugCategory.SQL_INJECTION, Severity.CRITICAL,
                        "SQL query built by string concatenation", "concatenation", "use prepared statements")),
                "tester", "2026-12-02");
    }

    private static BenchmarkCaseDefinition clean(String id) {
        return new BenchmarkCaseDefinition(id, "java", BugCategory.OTHER, Severity.LOW, true, "d",
                "src/B.java", "old", "new", "diff", "e", "r", List.of(), "tester", "2026-12-02");
    }

    private static final LoadedDataset DATASET = new LoadedDataset(new DatasetMeta("t", "1", "d"), "hash",
            List.of(buggy("C1", "java"), buggy("C2", "java"), clean("C3")));

    private static ProviderRegistry registry(Map<String, CodeReviewProvider> providers) {
        return new ProviderRegistry() {
            public Optional<CodeReviewProvider> find(String name) {
                return Optional.ofNullable(providers.get(name));
            }

            public List<String> names() {
                return List.copyOf(providers.keySet());
            }
        };
    }

    private static CodeReviewProvider lambda(Set<String> languages, Function<CodeChange, ReviewResult> fn) {
        return new CodeReviewProvider() {
            public String getProviderName() {
                return "lambda";
            }

            public ReviewResult review(CodeChange change) {
                return fn.apply(change);
            }

            public ProviderCapabilities getCapabilities() {
                return new ProviderCapabilities(languages, false, false, false, "test");
            }
        };
    }

    private static ParallelBenchmarkExecutor executor(Map<String, CodeReviewProvider> providers) {
        return new ParallelBenchmarkExecutor(DATASET, registry(providers), new StandardMetricCalculator());
    }

    private static BenchmarkConfiguration config(Duration timeout, String... providers) {
        return new BenchmarkConfiguration(List.of(providers), null, null, null, 1, 4, timeout, null);
    }

    private static ProviderSummary summaryOf(BenchmarkRunResult r, String name) {
        return r.summaries().stream().filter(s -> s.providerName().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void perfectProviderGetsFullPrecisionAndRecall() {
        var truth = DATASET.cases().stream().map(BenchmarkCaseDefinition::toGroundTruth).toList();
        var scenario = MockScenario.fromGroundTruth("perfect", truth, 1.0, 0.0, 1L, 0);
        var result = executor(Map.of("perfect", new MockReviewProvider("perfect", scenario)))
                .executeBenchmark(config(Duration.ofSeconds(5), "perfect"));

        ProviderSummary s = summaryOf(result, "perfect");
        assertThat(s.synthetic()).isTrue();
        assertThat(s.precision().getAsDouble()).isEqualTo(1.0);
        assertThat(s.recall().getAsDouble()).isEqualTo(1.0);
        assertThat(s.falsePositiveRate().getAsDouble()).isZero();
        assertThat(s.failureRate().getAsDouble()).isZero();
        assertThat(result.datasetHash()).isEqualTo("hash");
    }

    @Test
    void silentProviderMissesEverythingAndHasUndefinedPrecision() {
        var result = executor(Map.of("silent", lambda(Set.of(), c -> ReviewResult.of(List.of()))))
                .executeBenchmark(config(Duration.ofSeconds(5), "silent"));
        ProviderSummary s = summaryOf(result, "silent");
        assertThat(s.counts().fn()).isEqualTo(2);
        assertThat(s.recall().getAsDouble()).isZero();
        assertThat(s.precision()).isEmpty();
        assertThat(s.falsePositiveRate().getAsDouble()).isZero();
    }

    @Test
    void timeoutIsRecordedAndCountsAgainstRecall() {
        var hang = lambda(Set.of(), c -> {
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ReviewResult.of(List.of());
        });
        var result = executor(Map.of("hang", hang)).executeBenchmark(config(Duration.ofMillis(100), "hang"));
        assertThat(result.executions()).hasSize(3)
                .allSatisfy(e -> assertThat(e.status()).isEqualTo(ExecutionStatus.TIMEOUT));
        ProviderSummary s = summaryOf(result, "hang");
        assertThat(s.failureRate().getAsDouble()).isEqualTo(1.0);
        assertThat(s.counts().fn()).isEqualTo(2);
    }

    @Test
    void failuresAreCapturedPerKindAndDoNotAbortOtherProviders() {
        var truth = DATASET.cases().stream().map(BenchmarkCaseDefinition::toGroundTruth).toList();
        var good = new MockReviewProvider("good", MockScenario.fromGroundTruth("g", truth, 1.0, 0, 1L, 0));
        var providers = new LinkedHashMap<String, CodeReviewProvider>();
        providers.put("good", good);
        providers.put("boom", lambda(Set.of(), c -> {
            throw new IllegalStateException("kaput");
        }));
        providers.put("down", lambda(Set.of(), c -> {
            throw new ProviderException(ProviderException.Kind.UNAVAILABLE, "no docker");
        }));
        providers.put("bad", lambda(Set.of(), c -> {
            throw new ProviderException(ProviderException.Kind.MALFORMED, "garbage");
        }));
        providers.put("null", lambda(Set.of(), c -> null));

        var result = executor(providers).executeBenchmark(config(Duration.ofSeconds(5), "good", "boom", "down", "bad", "null"));

        assertThat(summaryOf(result, "good").recall().getAsDouble()).isEqualTo(1.0);
        assertThat(statuses(result, "boom")).containsOnly(ExecutionStatus.ERROR);
        assertThat(statuses(result, "down")).containsOnly(ExecutionStatus.UNAVAILABLE);
        assertThat(statuses(result, "bad")).containsOnly(ExecutionStatus.MALFORMED);
        assertThat(statuses(result, "null")).containsOnly(ExecutionStatus.MALFORMED);
        assertThat(result.executions()).hasSize(15);
        assertThat(result.executions().stream().filter(e -> e.status() == ExecutionStatus.ERROR).findFirst().orElseThrow()
                .errorMessage()).contains("kaput");
    }

    @Test
    void unsupportedLanguageIsSkippedNotScored() {
        var onlyPython = lambda(Set.of("python"), c -> ReviewResult.of(List.of()));
        var result = executor(Map.of("py", onlyPython)).executeBenchmark(config(Duration.ofSeconds(5), "py"));
        assertThat(statuses(result, "py")).containsOnly(ExecutionStatus.SKIPPED);
        ProviderSummary s = summaryOf(result, "py");
        assertThat(s.skippedExecutions()).isEqualTo(3);
        assertThat(s.counts().fn()).isZero();
        assertThat(s.failureRate()).isEmpty();
    }

    @Test
    void cleanCaseFindingsCountAsFalsePositivesAndFlagTheCase() {
        var noisy = lambda(Set.of(), c -> ReviewResult.of(List.of(new com.reviewbench.common.model.Finding(
                "src/B.java", 3, 3, BugCategory.OTHER, Severity.LOW, "style nit", null, null))));
        var result = executor(Map.of("noisy", noisy)).executeBenchmark(config(Duration.ofSeconds(5), "noisy"));
        ProviderSummary s = summaryOf(result, "noisy");
        assertThat(s.counts().cleanCases()).isEqualTo(1);
        assertThat(s.counts().cleanCasesFlagged()).isEqualTo(1);
        assertThat(s.falsePositiveRate().getAsDouble()).isEqualTo(1.0);
        assertThat(s.counts().fp()).isEqualTo(3);
    }

    @Test
    void providersReceiveIdenticalChangesWithoutGroundTruth() {
        var seen = new java.util.concurrent.CopyOnWriteArrayList<CodeChange>();
        var spy = lambda(Set.of(), c -> {
            seen.add(c);
            return ReviewResult.of(List.of());
        });
        executor(Map.of("spy", spy)).executeBenchmark(config(Duration.ofSeconds(5), "spy"));
        assertThat(seen).hasSize(3);
        assertThat(seen).allSatisfy(c -> assertThat(c.diff()).isEqualTo("diff"));
    }

    @Test
    void unknownProviderProducesWarningAndNoProvidersIsAnError() {
        var ok = lambda(Set.of(), c -> ReviewResult.of(List.of()));
        var result = executor(Map.of("ok", ok)).executeBenchmark(config(Duration.ofSeconds(5), "ok", "ghost"));
        assertThat(result.warnings()).anyMatch(w -> w.contains("ghost"));
        assertThatThrownBy(() -> executor(Map.of("ok", ok)).executeBenchmark(config(Duration.ofSeconds(5), "ghost")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void filtersAndRepeatsAreApplied() {
        var ok = lambda(Set.of(), c -> ReviewResult.of(List.of()));
        var cfg = new BenchmarkConfiguration(List.of("ok"), Set.of("SQL_INJECTION"), null, null, 3, 2,
                Duration.ofSeconds(5), null);
        var result = executor(Map.of("ok", ok)).executeBenchmark(cfg);
        assertThat(result.executions()).hasSize(2 * 3);
        assertThat(result.executions()).extracting(CaseExecution::caseKey).doesNotContain("C3");

        var none = new BenchmarkConfiguration(List.of("ok"), Set.of("PERFORMANCE"), null, null, 1, 2,
                Duration.ofSeconds(5), null);
        assertThatThrownBy(() -> executor(Map.of("ok", ok)).executeBenchmark(none))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invalidConfigurationIsRejected() {
        assertThatThrownBy(() -> BenchmarkConfiguration.of(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BenchmarkConfiguration(List.of("a"), null, null, null, 0, 1, Duration.ofSeconds(1), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BenchmarkConfiguration(List.of("a"), null, null, null, 1, 1, Duration.ZERO, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static List<ExecutionStatus> statuses(BenchmarkRunResult r, String provider) {
        return r.executions().stream().filter(e -> e.providerName().equals(provider)).map(CaseExecution::status).toList();
    }
}
