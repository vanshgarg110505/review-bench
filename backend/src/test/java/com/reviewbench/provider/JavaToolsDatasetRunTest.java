package com.reviewbench.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.reviewbench.dataset.DatasetLoader;
import com.reviewbench.execution.BenchmarkConfiguration;
import com.reviewbench.execution.ExecutionStatus;
import com.reviewbench.execution.ParallelBenchmarkExecutor;
import com.reviewbench.metrics.StandardMetricCalculator;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real Checkstyle and SpotBugs containers over the dataset. Skipped when the images are not built locally. */
class JavaToolsDatasetRunTest {

    @TempDir
    Path tmp;

    private static boolean hasImage(String image) {
        try {
            return new ProcessRunner.Default().run(List.of("docker", "image", "inspect", image), Duration.ofSeconds(20)).exitCode() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    @Test
    void realToolsRunOverTheDatasetAndNotAnalyzedIsNeverScoredAsClean() throws Exception {
        Assumptions.assumeTrue(hasImage("reviewbench/checkstyle:1") && hasImage("reviewbench/spotbugs:1"),
                "reviewbench/checkstyle:1 and reviewbench/spotbugs:1 images not available");

        var dataset = new DatasetLoader().load(Path.of("..", "dataset"));
        var settings = (java.util.function.Function<String, SandboxedJavaTool.Settings>) image ->
                new SandboxedJavaTool.Settings("docker", image, tmp, Duration.ofSeconds(180), "512m", "1");
        Map<String, CodeReviewProvider> providers = Map.of(
                "local-checkstyle", new CheckstyleProvider(settings.apply("reviewbench/checkstyle:1"), new ProcessRunner.Default()),
                "local-spotbugs", new SpotBugsProvider(settings.apply("reviewbench/spotbugs:1"), new ProcessRunner.Default()));
        ProviderRegistry registry = new ProviderRegistry() {
            public Optional<CodeReviewProvider> find(String n) {
                return Optional.ofNullable(providers.get(n));
            }

            public List<String> names() {
                return List.copyOf(providers.keySet());
            }
        };
        var cfg = new BenchmarkConfiguration(List.of("local-checkstyle", "local-spotbugs"), null, null, null, 1, 2,
                Duration.ofSeconds(180), null);
        var result = new ParallelBenchmarkExecutor(dataset, registry, new StandardMetricCalculator()).executeBenchmark(cfg);

        for (var s : result.summaries()) {
            Map<ExecutionStatus, Long> byStatus = result.executions().stream().filter(e -> e.providerName().equals(s.providerName()))
                    .collect(Collectors.groupingBy(e -> e.status(), Collectors.counting()));
            System.out.printf("REAL %s: tp=%d fp=%d fn=%d cleanCounted=%d flagged=%d notAnalyzed=%d statuses=%s precision=%s recall=%s%n",
                    s.providerName(), s.counts().tp(), s.counts().fp(), s.counts().fn(), s.counts().cleanCases(),
                    s.counts().cleanCasesFlagged(), byStatus.getOrDefault(ExecutionStatus.NOT_ANALYZED, 0L), byStatus,
                    s.precision(), s.recall());
            assertThat(s.synthetic()).isFalse();
        }

        long javaCases = dataset.cases().stream().filter(c -> c.language().equals("java")).count();
        var spot = result.executions().stream().filter(e -> e.providerName().equals("local-spotbugs")).toList();
        var skipped = spot.stream().filter(e -> e.status() == ExecutionStatus.SKIPPED).count();
        var notAnalyzed = spot.stream().filter(e -> e.status() == ExecutionStatus.NOT_ANALYZED).toList();
        assertThat(skipped).as("non-Java cases are skipped, not scored").isEqualTo(dataset.cases().size() - javaCases);
        assertThat(notAnalyzed).as("files that do not compile standalone must surface as NOT_ANALYZED").isNotEmpty();
        assertThat(notAnalyzed).allSatisfy(e -> assertThat(e.outcome()).isNull());

        var spotSummary = result.summaries().stream().filter(s -> s.providerName().equals("local-spotbugs")).findFirst().orElseThrow();
        assertThat(spotSummary.failedExecutions()).isEqualTo(notAnalyzed.size());
        long cleanJava = dataset.cases().stream().filter(c -> c.language().equals("java") && c.clean()).count();
        long cleanNotAnalyzed = notAnalyzed.stream()
                .filter(e -> dataset.cases().stream().anyMatch(c -> c.id().equals(e.caseKey()) && c.clean())).count();
        assertThat(spotSummary.counts().cleanCases()).as("failed clean cases are not true negatives")
                .isEqualTo(cleanJava - cleanNotAnalyzed);
    }
}
