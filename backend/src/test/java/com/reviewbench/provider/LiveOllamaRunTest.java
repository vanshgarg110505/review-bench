package com.reviewbench.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.reviewbench.dataset.DatasetLoader;
import com.reviewbench.execution.BenchmarkConfiguration;
import com.reviewbench.execution.CaseExecution;
import com.reviewbench.execution.ExecutionStatus;
import com.reviewbench.execution.ParallelBenchmarkExecutor;
import com.reviewbench.metrics.StandardMetricCalculator;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Runs the real adapter against a real local model through the real executor. Skipped unless an Ollama server with
 * the model is reachable (docker run ollama/ollama; ollama pull qwen2.5-coder:1.5b). Asserts pipeline invariants only,
 * never model quality: a small model's score is a measurement, not a requirement.
 */
class LiveOllamaRunTest {

    private static final String BASE = "http://localhost:11434/v1";
    private static final String MODEL = System.getProperty("ollama.model", "qwen2.5-coder:1.5b");

    private static boolean modelAvailable() {
        try {
            var res = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build().send(
                    HttpRequest.newBuilder(URI.create("http://localhost:11434/api/tags")).timeout(Duration.ofSeconds(5)).build(),
                    HttpResponse.BodyHandlers.ofString());
            return res.statusCode() == 200 && res.body().contains("\"" + MODEL + "\"");
        } catch (Exception e) {
            return false;
        }
    }

    @Test
    void realModelThroughTheRealAdapterAndExecutor() throws Exception {
        Assumptions.assumeTrue(modelAvailable(), "Ollama with " + MODEL + " not reachable on localhost:11434");

        var dataset = new DatasetLoader().load(Path.of("..", "dataset"));
        var settings = new OpenAiCompatibleProvider.Settings("llm-ollama", BASE, MODEL, false, true,
                Duration.ofSeconds(120), 60_000, null, null);
        var provider = new OpenAiCompatibleProvider(settings, Optional::empty, OpenAiCompatibleProvider.defaultClient());
        ProviderRegistry registry = new ProviderRegistry() {
            public Optional<CodeReviewProvider> find(String n) {
                return n.equals("llm-ollama") ? Optional.of(provider) : Optional.empty();
            }

            public List<String> names() {
                return List.of("llm-ollama");
            }
        };
        // One case at a time: a CPU-bound local model gives the most honest latency when not contended.
        var cfg = new BenchmarkConfiguration(List.of("llm-ollama"), null, null, null, 1, 1, Duration.ofSeconds(150), null);
        var result = new ParallelBenchmarkExecutor(dataset, registry, new StandardMetricCalculator()).executeBenchmark(cfg);

        var s = result.summaries().get(0);
        Map<ExecutionStatus, Long> byStatus = result.executions().stream()
                .collect(Collectors.groupingBy(CaseExecution::status, Collectors.counting()));
        long withTokens = result.executions().stream()
                .filter(e -> e.result() != null && e.result().tokensIn() != null && e.result().tokensIn() > 0).count();
        System.out.printf("LIVE %s: statuses=%s tp=%d fp=%d fn=%d clean=%d flagged=%d precision=%s recall=%s avgLatencyMs=%s tokensReportedOn=%d%n",
                MODEL, byStatus, s.counts().tp(), s.counts().fp(), s.counts().fn(), s.counts().cleanCases(),
                s.counts().cleanCasesFlagged(), s.precision(), s.recall(), s.averageLatencyMs(), withTokens);
        result.executions().stream().filter(e -> e.status().isFailure()).limit(8)
                .forEach(e -> System.out.println("  FAILED " + e.caseKey() + " " + e.status() + ": " + e.errorMessage()));
        result.executions().stream().filter(e -> e.outcome() != null && !e.outcome().matched().isEmpty()).limit(6)
                .forEach(e -> System.out.println("  HIT " + e.caseKey() + " " + e.outcome().matched().get(0).provided().category()
                        + " L" + e.outcome().matched().get(0).provided().lineStart() + ": "
                        + e.outcome().matched().get(0).provided().message()));

        assertThat(s.synthetic()).isFalse();
        assertThat(result.executions()).hasSize(dataset.cases().size());
        assertThat(byStatus.getOrDefault(ExecutionStatus.OK, 0L)).as("at least some calls produced parseable output").isPositive();
        assertThat(withTokens).as("the server reports token usage").isPositive();
        assertThat(s.counts().tp() + s.counts().fn()).as("every ground-truth defect is accounted for").isEqualTo(28);
    }
}
