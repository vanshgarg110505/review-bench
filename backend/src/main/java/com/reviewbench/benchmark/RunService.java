package com.reviewbench.benchmark;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reviewbench.benchmark.entity.BenchmarkExecutionEntity;
import com.reviewbench.benchmark.entity.BenchmarkRunEntity;
import com.reviewbench.benchmark.entity.EvaluationResultEntity;
import com.reviewbench.benchmark.entity.ProviderEntity;
import com.reviewbench.benchmark.entity.ReviewFindingEntity;
import com.reviewbench.benchmark.repository.BenchmarkExecutionRepository;
import com.reviewbench.benchmark.repository.BenchmarkRunRepository;
import com.reviewbench.benchmark.repository.EvaluationResultRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.benchmark.repository.ReviewFindingRepository;
import com.reviewbench.common.model.Finding;
import com.reviewbench.configuration.ReviewBenchProperties;
import com.reviewbench.dataset.BenchmarkCaseDefinition;
import com.reviewbench.dataset.DatasetService;
import com.reviewbench.evaluation.EvaluationOutcome;
import com.reviewbench.execution.BenchmarkConfiguration;
import com.reviewbench.execution.BenchmarkRunResult;
import com.reviewbench.execution.CaseExecution;
import com.reviewbench.execution.ParallelBenchmarkExecutor;
import com.reviewbench.metrics.MetricCalculator;
import com.reviewbench.metrics.ProviderSummary;
import com.reviewbench.metrics.SummaryAggregator;
import com.reviewbench.provider.ProviderFactory;
import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Creates runs, executes them in the background, and persists every outcome including failures. */
@Service
public class RunService {

    private static final Logger log = LoggerFactory.getLogger(RunService.class);
    public static final String APP_VERSION = "0.1.0";

    private final DatasetService datasetService;
    private final ProviderFactory providerFactory;
    private final MetricCalculator calculator;
    private final BenchmarkRunRepository runs;
    private final BenchmarkExecutionRepository executions;
    private final ReviewFindingRepository findings;
    private final EvaluationResultRepository results;
    private final ProviderRepository providers;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final ReviewBenchProperties props;
    private final com.reviewbench.reporting.ReportService reportService;
    private final com.reviewbench.configuration.ProviderSettingsService settings;
    private final ExecutorService runner = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(10), r -> {
                Thread t = new Thread(r, "benchmark-runner");
                t.setDaemon(true);
                return t;
            });

    public RunService(DatasetService datasetService, ProviderFactory providerFactory, MetricCalculator calculator,
                      BenchmarkRunRepository runs, BenchmarkExecutionRepository executions,
                      ReviewFindingRepository findings, EvaluationResultRepository results,
                      ProviderRepository providers, TransactionTemplate tx, ObjectMapper mapper,
                      ReviewBenchProperties props, com.reviewbench.reporting.ReportService reportService,
                      com.reviewbench.configuration.ProviderSettingsService settings) {
        this.datasetService = datasetService;
        this.providerFactory = providerFactory;
        this.calculator = calculator;
        this.runs = runs;
        this.executions = executions;
        this.findings = findings;
        this.results = results;
        this.providers = providers;
        this.tx = tx;
        this.mapper = mapper;
        this.props = props;
        this.reportService = reportService;
        this.settings = settings;
        failInterruptedRuns();
    }

    /** A run left RUNNING/PENDING by a previous process can never finish; mark it so it is not silently lost. */
    private void failInterruptedRuns() {
        for (BenchmarkRunEntity r : runs.findAll()) {
            if (r.getStatus().equals("RUNNING") || r.getStatus().equals("PENDING")) {
                r.setStatus("FAILED");
                r.setErrorMessage("Interrupted by application restart");
                r.setFinishedAt(Instant.now());
                runs.save(r);
            }
        }
    }

    public Long start(BenchmarkConfiguration config, String requestedBy) {
        long cases = datasetService.dataset().cases().stream()
                .filter(c -> config.caseIds().isEmpty() || config.caseIds().contains(c.id()))
                .filter(c -> config.languages().isEmpty() || config.languages().contains(c.language()))
                .filter(c -> config.categories().isEmpty() || config.categories().contains(c.category().name()))
                .count();
        if (cases == 0) {
            throw new IllegalArgumentException("No benchmark cases match the selection");
        }
        List<String> unknown = config.providers().stream().filter(p -> providerFactory.find(p).isEmpty()).toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("Unknown providers: " + unknown);
        }
        List<String> disabled = config.providers().stream().filter(p -> !settings.isEnabled(p)).toList();
        if (!disabled.isEmpty()) {
            throw new IllegalArgumentException("Providers are disabled in settings: " + disabled);
        }
        String configJson = json(config);
        BenchmarkRunEntity run = new BenchmarkRunEntity();
        run.setDatasetId(datasetService.datasetId());
        run.setStatus("PENDING");
        run.setConfigJson(configJson);
        run.setConfigHash(sha256(configJson));
        run.setDatasetHash(datasetService.dataset().contentHash());
        run.setAppVersion(APP_VERSION);
        run.setTotalExecutions((int) (cases * config.providers().size() * config.repeats()));
        run.setCreatedBy(requestedBy);
        Long id = runs.save(run).getId();
        try {
            runner.execute(() -> execute(id, config));
        } catch (RejectedExecutionException e) {
            fail(id, "Run queue is full; try again later");
            throw new IllegalStateException("Run queue is full; try again later");
        }
        return id;
    }

    void execute(Long runId, BenchmarkConfiguration config) {
        try {
            updateRun(runId, r -> {
                r.setStatus("RUNNING");
                r.setStartedAt(Instant.now());
            });
            var executor = new ParallelBenchmarkExecutor(datasetService.dataset(), providerFactory, calculator);
            long[] lastWrite = {0};
            BenchmarkRunResult result = executor.executeBenchmark(config, done -> {
                long now = System.currentTimeMillis();
                if (now - lastWrite[0] > 500) {
                    lastWrite[0] = now;
                    updateRun(runId, r -> r.setCompletedExecutions(done));
                }
            });
            tx.executeWithoutResult(s -> persist(runId, config, result));
        } catch (RuntimeException e) {
            log.error("Run {} failed", runId, e);
            fail(runId, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void persist(Long runId, BenchmarkConfiguration config, BenchmarkRunResult result) {
        Map<String, BenchmarkCaseDefinition> caseDefs = new HashMap<>();
        datasetService.dataset().cases().forEach(c -> caseDefs.put(c.id(), c));
        Map<String, Long> providerIds = new HashMap<>();
        for (ProviderSummary s : result.summaries()) {
            providerIds.put(s.providerName(), ensureProvider(s.providerName()).getId());
        }

        for (CaseExecution e : result.executions()) {
            BenchmarkExecutionEntity be = new BenchmarkExecutionEntity();
            be.setRunId(runId);
            be.setCaseId(datasetService.caseIds().get(e.caseKey()));
            be.setProviderId(providerIds.get(e.providerName()));
            be.setRepeatIndex(e.repeatIndex());
            be.setStatus(e.status().name());
            be.setLatencyMs(e.latencyMs());
            be.setErrorMessage(truncate(e.errorMessage(), 2000));
            if (e.result() != null) {
                be.setTokensIn(e.result().tokensIn());
                be.setTokensOut(e.result().tokensOut());
                if (e.result().costUsd() != null) {
                    be.setCostUsd(BigDecimal.valueOf(e.result().costUsd()).setScale(6, RoundingMode.HALF_UP));
                }
                be.setRawResponse(truncate(e.result().rawResponse(), 100_000));
            }
            be = executions.save(be);
            if (e.outcome() != null) {
                persistFindings(be.getId(), e);
            }
        }

        Map<String, List<Finding>> truth = new HashMap<>();
        caseDefs.values().forEach(c -> truth.put(c.id(), c.toGroundTruth().findings()));
        SummaryAggregator aggregator = new SummaryAggregator(calculator);
        for (ProviderSummary overall : result.summaries()) {
            Long pid = providerIds.get(overall.providerName());
            boolean synthetic = overall.synthetic();
            List<CaseExecution> mine = result.executions().stream()
                    .filter(e -> e.providerName().equals(overall.providerName())).toList();
            results.save(toEntity(runId, pid, "OVERALL", "", overall));
            if (config.repeats() > 1) {
                mine.stream().map(CaseExecution::repeatIndex).distinct().sorted().forEach(rep ->
                        results.save(toEntity(runId, pid, "REPEAT", String.valueOf(rep), aggregator.summarize(
                                overall.providerName(), synthetic,
                                mine.stream().filter(e -> e.repeatIndex() == rep).toList(), truth))));
            }
            mine.stream().map(e -> caseDefs.get(e.caseKey()).category().name()).distinct().sorted().forEach(cat ->
                    results.save(toEntity(runId, pid, "CATEGORY", cat, aggregator.summarize(overall.providerName(),
                            synthetic, mine.stream().filter(e -> caseDefs.get(e.caseKey()).category().name().equals(cat)).toList(), truth))));
            mine.stream().map(e -> caseDefs.get(e.caseKey()).language()).distinct().sorted().forEach(lang ->
                    results.save(toEntity(runId, pid, "LANGUAGE", lang, aggregator.summarize(overall.providerName(),
                            synthetic, mine.stream().filter(e -> caseDefs.get(e.caseKey()).language().equals(lang)).toList(), truth))));
        }

        BenchmarkRunEntity run = runs.findById(runId).orElseThrow();
        run.setStatus("COMPLETED");
        run.setCompletedExecutions(result.executions().size());
        run.setTotalExecutions(result.executions().size());
        run.setStartedAt(result.startedAt());
        run.setFinishedAt(result.finishedAt());
        run.setWarningsJson(json(result.warnings()));
        runs.save(run);
        reportService.generateAndStore(runId);
    }

    private void persistFindings(Long executionId, CaseExecution e) {
        EvaluationOutcome o = e.outcome();
        List<Long> gtIds = datasetService.groundTruthIds().getOrDefault(e.caseKey(), List.of());
        for (EvaluationOutcome.Match m : o.matched()) {
            Long gtId = m.truthIndex() < gtIds.size() ? gtIds.get(m.truthIndex()) : null;
            findings.save(finding(executionId, m.provided(), "TRUE_POSITIVE", gtId, m.score()));
        }
        o.falsePositives().forEach(f -> findings.save(finding(executionId, f, "FALSE_POSITIVE", null, null)));
        o.duplicates().forEach(f -> findings.save(finding(executionId, f, "DUPLICATE", null, null)));
    }

    private static ReviewFindingEntity finding(Long executionId, Finding f, String outcome, Long gtId, Double score) {
        ReviewFindingEntity r = new ReviewFindingEntity();
        r.setExecutionId(executionId);
        r.setFilePath(truncate(f.filePath(), 500));
        r.setLineStart(Math.max(1, f.lineStart()));
        r.setLineEnd(Math.max(r.getLineStart(), f.lineEnd()));
        r.setCategory(f.category().name());
        r.setSeverity(f.severity() == null ? "MEDIUM" : f.severity().name());
        r.setMessage(truncate(f.message() == null ? "" : f.message(), 4000));
        r.setRootCause(truncate(f.rootCause(), 1000));
        r.setSuggestion(truncate(f.suggestion(), 4000));
        r.setOutcome(outcome);
        r.setMatchedGroundTruthId(gtId);
        r.setMatchScore(score);
        return r;
    }

    private static EvaluationResultEntity toEntity(Long runId, Long providerId, String scope, String value,
                                                   ProviderSummary s) {
        EvaluationResultEntity e = new EvaluationResultEntity();
        e.setRunId(runId);
        e.setProviderId(providerId);
        e.setScope(scope);
        e.setScopeValue(value);
        e.setTp(s.counts().tp());
        e.setFp(s.counts().fp());
        e.setFn(s.counts().fn());
        e.setCleanCases(s.counts().cleanCases());
        e.setCleanCasesFlagged(s.counts().cleanCasesFlagged());
        e.setTotalExecutions(s.totalExecutions());
        e.setFailedExecutions(s.failedExecutions());
        e.setSkippedExecutions(s.skippedExecutions());
        e.setPrecisionValue(nullable(s.precision()));
        e.setRecallValue(nullable(s.recall()));
        e.setF1Value(nullable(s.f1()));
        e.setFalsePositiveRate(nullable(s.falsePositiveRate()));
        e.setSeverityWeightedRecall(nullable(s.severityWeightedRecall()));
        e.setCriticalDetectionRate(nullable(s.criticalDetectionRate()));
        e.setDuplicateRate(nullable(s.duplicateRate()));
        e.setAvgLatencyMs(nullable(s.averageLatencyMs()));
        e.setFailureRate(nullable(s.failureRate()));
        e.setCostPerReview(nullable(s.costPerReview()));
        e.setCostPerTruePositive(nullable(s.costPerTruePositive()));
        e.setActionabilityHeuristic(nullable(s.actionabilityAll()));
        e.setActionabilityTruePositives(nullable(s.actionabilityTruePositives()));
        return e;
    }

    private ProviderEntity ensureProvider(String key) {
        return settings.ensureProvider(key);
    }

    private void updateRun(Long id, java.util.function.Consumer<BenchmarkRunEntity> change) {
        tx.executeWithoutResult(s -> runs.findById(id).ifPresent(r -> {
            change.accept(r);
            runs.save(r);
        }));
    }

    private void fail(Long id, String message) {
        updateRun(id, r -> {
            r.setStatus("FAILED");
            r.setErrorMessage(truncate(message, 2000));
            r.setFinishedAt(Instant.now());
        });
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize", e);
        }
    }

    private static Double nullable(OptionalDouble d) {
        return d.isPresent() && !Double.isNaN(d.getAsDouble()) ? d.getAsDouble() : null;
    }

    private static String truncate(String s, int max) {
        return s == null ? null : (s.length() > max ? s.substring(0, max) : s);
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @PreDestroy
    void shutdown() {
        runner.shutdownNow();
    }
}
