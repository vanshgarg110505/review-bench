package com.reviewbench.execution;

import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.dataset.BenchmarkCaseDefinition;
import com.reviewbench.dataset.DatasetLoader.LoadedDataset;
import com.reviewbench.evaluation.BenchmarkEvaluator;
import com.reviewbench.evaluation.MatchingBenchmarkEvaluator;
import com.reviewbench.metrics.MetricCalculator;
import com.reviewbench.metrics.ProviderSummary;
import com.reviewbench.metrics.SummaryAggregator;
import com.reviewbench.provider.CodeReviewProvider;
import com.reviewbench.provider.ProviderRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends every selected case to every selected provider (identical {@link CodeChange}, no ground truth),
 * enforces a per-call timeout, records every outcome including failures, evaluates successes against
 * ground truth and aggregates per-provider metrics. One provider's failure never aborts the run.
 */
public class ParallelBenchmarkExecutor implements BenchmarkExecutor {

    private static final Logger log = LoggerFactory.getLogger(ParallelBenchmarkExecutor.class);

    private final LoadedDataset dataset;
    private final ProviderRegistry registry;
    private final MetricCalculator calculator;

    public ParallelBenchmarkExecutor(LoadedDataset dataset, ProviderRegistry registry, MetricCalculator calculator) {
        this.dataset = dataset;
        this.registry = registry;
        this.calculator = calculator;
    }

    @Override
    public BenchmarkRunResult executeBenchmark(BenchmarkConfiguration config) {
        return executeBenchmark(config, done -> { });
    }

    /** {@code progress} receives the number of finished provider calls as the run proceeds. */
    public BenchmarkRunResult executeBenchmark(BenchmarkConfiguration config, java.util.function.IntConsumer progress) {
        Instant started = Instant.now();
        List<String> warnings = new ArrayList<>();
        List<BenchmarkCaseDefinition> cases = select(config);
        if (cases.isEmpty()) {
            throw new IllegalArgumentException("No benchmark cases match the selection");
        }

        Map<String, CodeReviewProvider> providers = new java.util.LinkedHashMap<>();
        for (String name : config.providers()) {
            registry.find(name).ifPresentOrElse(p -> providers.put(name, p),
                    () -> warnings.add("Unknown provider '" + name + "' was not executed"));
        }
        if (providers.isEmpty()) {
            throw new IllegalArgumentException("None of the requested providers exist: " + config.providers());
        }

        BenchmarkEvaluator evaluator = new MatchingBenchmarkEvaluator(config.matcher());
        List<CaseExecution> executions = runAll(config, cases, providers, evaluator, progress);
        executions.sort(Comparator.comparing(CaseExecution::providerName)
                .thenComparing(CaseExecution::caseKey).thenComparingInt(CaseExecution::repeatIndex));

        Map<String, List<Finding>> truth = new HashMap<>();
        cases.forEach(c -> truth.put(c.id(), c.toGroundTruth().findings()));
        SummaryAggregator aggregator = new SummaryAggregator(calculator);
        List<ProviderSummary> summaries = new ArrayList<>();
        for (var entry : providers.entrySet()) {
            List<CaseExecution> mine = executions.stream().filter(e -> e.providerName().equals(entry.getKey())).toList();
            summaries.add(aggregator.summarize(entry.getKey(), entry.getValue().getCapabilities().synthetic(), mine, truth));
        }
        return new BenchmarkRunResult(config, dataset.meta().name(), dataset.meta().version(), dataset.contentHash(),
                started, Instant.now(), List.copyOf(executions), List.copyOf(summaries), List.copyOf(warnings));
    }

    List<BenchmarkCaseDefinition> select(BenchmarkConfiguration c) {
        return dataset.cases().stream()
                .filter(x -> c.caseIds().isEmpty() || c.caseIds().contains(x.id()))
                .filter(x -> c.languages().isEmpty() || c.languages().contains(x.language()))
                .filter(x -> c.categories().isEmpty() || c.categories().contains(x.category().name()))
                .toList();
    }

    private List<CaseExecution> runAll(BenchmarkConfiguration config, List<BenchmarkCaseDefinition> cases,
                                       Map<String, CodeReviewProvider> providers, BenchmarkEvaluator evaluator,
                                       java.util.function.IntConsumer progress) {
        java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
        // Pool 1 runs tasks; pool 2 runs the provider calls so a hung call can be timed out and interrupted.
        try (ExecutorService taskPool = Executors.newFixedThreadPool(config.parallelism());
             ExecutorService callPool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<CaseExecution>> futures = new ArrayList<>();
            for (var entry : providers.entrySet()) {
                for (BenchmarkCaseDefinition c : cases) {
                    for (int r = 0; r < config.repeats(); r++) {
                        int repeat = r;
                        futures.add(taskPool.submit(() -> {
                            CaseExecution result = runOne(entry.getKey(), entry.getValue(), c, repeat,
                                    config.timeout(), callPool, evaluator);
                            progress.accept(done.incrementAndGet());
                            return result;
                        }));
                    }
                }
            }
            List<CaseExecution> out = new ArrayList<>();
            for (Future<CaseExecution> f : futures) {
                try {
                    out.add(f.get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Benchmark interrupted", e);
                } catch (ExecutionException e) {
                    throw new IllegalStateException("Unexpected executor failure", e.getCause());
                }
            }
            return out;
        }
    }

    private CaseExecution runOne(String name, CodeReviewProvider provider, BenchmarkCaseDefinition c, int repeat,
                                 Duration timeout, ExecutorService callPool, BenchmarkEvaluator evaluator) {
        if (!provider.getCapabilities().supports(c.language())) {
            return new CaseExecution(c.id(), name, repeat, ExecutionStatus.SKIPPED, 0,
                    "Language '" + c.language() + "' not supported by provider", null, null);
        }
        CodeChange change = c.toCodeChange();
        long begin = System.nanoTime();
        Callable<ReviewResult> call = () -> provider.review(change);
        Future<ReviewResult> future = callPool.submit(call);
        try {
            ReviewResult result = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            long ms = elapsedMs(begin);
            if (result == null) {
                return failure(c, name, repeat, ExecutionStatus.MALFORMED, ms, "Provider returned null");
            }
            return new CaseExecution(c.id(), name, repeat, ExecutionStatus.OK, ms, null, result,
                    evaluator.evaluate(result, c.toGroundTruth()));
        } catch (TimeoutException e) {
            future.cancel(true);
            return failure(c, name, repeat, ExecutionStatus.TIMEOUT, elapsedMs(begin), "Timed out after " + timeout);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return failure(c, name, repeat, ExecutionStatus.ERROR, elapsedMs(begin), "Interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            ExecutionStatus status = ExecutionStatus.ERROR;
            if (cause instanceof ProviderException pe) {
                status = switch (pe.kind()) {
                    case UNAVAILABLE -> ExecutionStatus.UNAVAILABLE;
                    case MALFORMED -> ExecutionStatus.MALFORMED;
                    case NOT_ANALYZED -> ExecutionStatus.NOT_ANALYZED;
                    case ERROR -> ExecutionStatus.ERROR;
                };
            }
            log.warn("Provider {} failed on case {}: {}", name, c.id(), cause.toString());
            return failure(c, name, repeat, status, elapsedMs(begin), String.valueOf(cause.getMessage()));
        }
    }

    private static CaseExecution failure(BenchmarkCaseDefinition c, String name, int repeat, ExecutionStatus status,
                                         long ms, String message) {
        return new CaseExecution(c.id(), name, repeat, status, ms, message, null, null);
    }

    private static long elapsedMs(long beginNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - beginNanos);
    }
}
