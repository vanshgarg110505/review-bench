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
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real Semgrep over the whole dataset through the real executor. Skipped when the image is missing. */
class SemgrepDatasetRunTest {

    @TempDir
    Path tmp;

    @Test
    void realSemgrepRunProducesNonSyntheticScoredResults() throws Exception {
        boolean present;
        try {
            present = new ProcessRunner.Default().run(List.of("docker", "image", "inspect", "reviewbench/semgrep:1"),
                    Duration.ofSeconds(20)).exitCode() == 0;
        } catch (Exception e) {
            present = false;
        }
        Assumptions.assumeTrue(present, "reviewbench/semgrep:1 image not available");

        var dataset = new DatasetLoader().load(Path.of("..", "dataset"));
        var settings = new LocalStaticAnalysisProvider.Settings("docker", "reviewbench/semgrep:1",
                Path.of("..", "providers", "semgrep-rules").toAbsolutePath().normalize(), tmp,
                Duration.ofSeconds(120), "512m", "1");
        var provider = new LocalStaticAnalysisProvider(settings, new ProcessRunner.Default());
        ProviderRegistry registry = new ProviderRegistry() {
            public Optional<CodeReviewProvider> find(String n) {
                return n.equals("local-semgrep") ? Optional.of(provider) : Optional.empty();
            }

            public List<String> names() {
                return List.of("local-semgrep");
            }
        };
        var cfg = new BenchmarkConfiguration(List.of("local-semgrep"), null, null, null, 1, 4,
                Duration.ofSeconds(120), null);
        var result = new ParallelBenchmarkExecutor(dataset, registry, new StandardMetricCalculator()).executeBenchmark(cfg);

        var s = result.summaries().get(0);
        System.out.printf("REAL semgrep: tp=%d fp=%d fn=%d clean=%d flagged=%d failed=%d precision=%s recall=%s fpr=%s%n",
                s.counts().tp(), s.counts().fp(), s.counts().fn(), s.counts().cleanCases(),
                s.counts().cleanCasesFlagged(), s.failedExecutions(), s.precision(), s.recall(), s.falsePositiveRate());
        result.executions().stream().filter(e -> e.status().isFailure())
                .forEach(e -> System.out.println("FAILED " + e.caseKey() + " " + e.status() + " " + e.errorMessage()));

        assertThat(s.synthetic()).isFalse();
        assertThat(result.executions().stream().filter(e -> e.status() == ExecutionStatus.OK).count()).isPositive();
        assertThat(s.failedExecutions()).isZero();
        assertThat(s.counts().tp() + s.counts().fn()).isEqualTo(28);
    }
}
