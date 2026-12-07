package com.reviewbench.reporting;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reviewbench.benchmark.dto.Dtos.MetricsDto;
import com.reviewbench.benchmark.entity.BenchmarkExecutionEntity;
import com.reviewbench.benchmark.entity.BenchmarkReportEntity;
import com.reviewbench.benchmark.entity.BenchmarkRunEntity;
import com.reviewbench.benchmark.entity.EvaluationResultEntity;
import com.reviewbench.benchmark.entity.ProviderEntity;
import com.reviewbench.benchmark.entity.ReviewFindingEntity;
import com.reviewbench.benchmark.repository.BenchmarkExecutionRepository;
import com.reviewbench.benchmark.repository.BenchmarkReportRepository;
import com.reviewbench.benchmark.repository.BenchmarkRunRepository;
import com.reviewbench.benchmark.repository.EvaluationResultRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.benchmark.repository.ReviewFindingRepository;
import com.reviewbench.common.error.NotFoundException;
import com.reviewbench.dataset.BenchmarkCaseDefinition;
import com.reviewbench.dataset.DatasetService;
import com.reviewbench.provider.ProviderFactory;
import com.reviewbench.reporting.ReportModel.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds reports only from persisted run data; nothing is recomputed or invented. */
@Service
public class ReportService {

    private static final String SYNTHETIC_NOTE =
            "This run includes SYNTHETIC mock providers. Their numbers exercise the pipeline and are not real provider performance.";

    private final BenchmarkRunRepository runs;
    private final BenchmarkExecutionRepository executions;
    private final ReviewFindingRepository findings;
    private final EvaluationResultRepository results;
    private final ProviderRepository providers;
    private final BenchmarkReportRepository reports;
    private final DatasetService datasetService;
    private final ProviderFactory providerFactory;
    private final ObjectMapper mapper;

    public ReportService(BenchmarkRunRepository runs, BenchmarkExecutionRepository executions,
                         ReviewFindingRepository findings, EvaluationResultRepository results,
                         ProviderRepository providers, BenchmarkReportRepository reports,
                         DatasetService datasetService, ProviderFactory providerFactory, ObjectMapper mapper) {
        this.runs = runs;
        this.executions = executions;
        this.findings = findings;
        this.results = results;
        this.providers = providers;
        this.reports = reports;
        this.datasetService = datasetService;
        this.providerFactory = providerFactory;
        this.mapper = mapper;
    }

    /** Builds and stores the report for a completed run. Called once, when the run completes. */
    @Transactional
    public void generateAndStore(Long runId) {
        if (reports.findByRunId(runId).isPresent()) {
            return;
        }
        try {
            String json = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(build(runId));
            BenchmarkReportEntity e = new BenchmarkReportEntity();
            e.setRunId(runId);
            e.setFormatVersion(ReportModel.FORMAT_VERSION);
            e.setJsonPayload(json);
            e.setChecksum(sha256(json));
            e.setGeneratedAt(Instant.now());
            reports.save(e);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize report", ex);
        }
    }

    @Transactional(readOnly = true)
    public StoredReport get(Long runId) {
        BenchmarkRunEntity run = runs.findById(runId).orElseThrow(() -> new NotFoundException("Run not found: " + runId));
        BenchmarkReportEntity e = reports.findByRunId(runId).orElseThrow(() -> {
            if (!run.getStatus().equals("COMPLETED")) {
                return new IllegalStateException("Report is only available for completed runs (status: " + run.getStatus() + ")");
            }
            return new NotFoundException("No report stored for run " + runId);
        });
        try {
            return new StoredReport(e.getJsonPayload(), e.getChecksum(), e.getGeneratedAt(),
                    mapper.readValue(e.getJsonPayload(), Report.class));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Stored report is unreadable", ex);
        }
    }

    public record StoredReport(String json, String checksum, Instant generatedAt, Report report) {}

    public String findingsCsv(Report r) {
        CsvWriter csv = new CsvWriter().row(List.of("run_id", "dataset", "dataset_version", "provider", "synthetic",
                "case_id", "repeat", "record_type", "execution_status", "file_path", "line_start", "line_end",
                "category", "severity", "message", "match_score"));
        Map<String, Boolean> synthetic = r.providers().stream()
                .collect(Collectors.toMap(ProviderInfo::key, ProviderInfo::synthetic));
        String runId = String.valueOf(r.run().id());
        for (ExecutionInfo e : r.executions()) {
            for (FindingInfo f : e.findings()) {
                csv.row(java.util.Arrays.asList(runId, r.dataset().name(), r.dataset().version(), e.provider(),
                        synthetic.get(e.provider()), e.caseId(), e.repeat(), f.outcome(), e.status(), f.filePath(),
                        f.lineStart(), f.lineEnd(), f.category(), f.severity(), f.message(), f.matchScore()));
            }
        }
        for (MissedRow m : r.falseNegatives()) {
            csv.row(java.util.Arrays.asList(runId, r.dataset().name(), r.dataset().version(), m.provider(),
                    synthetic.get(m.provider()), m.caseId(), m.repeat(), "FALSE_NEGATIVE", m.reason(), null,
                    m.lineStart(), m.lineEnd(), m.category(), m.severity(), m.message(), null));
        }
        for (ErrorRow e : r.errors()) {
            csv.row(java.util.Arrays.asList(runId, r.dataset().name(), r.dataset().version(), e.provider(),
                    synthetic.get(e.provider()), e.caseId(), e.repeat(), "EXECUTION_ERROR", e.status(), null, null,
                    null, null, null, e.message(), null));
        }
        return csv.toString();
    }

    public String metricsCsv(Report r) {
        CsvWriter csv = new CsvWriter().row(List.of("run_id", "provider", "synthetic", "scope", "scope_value", "tp", "fp",
                "fn", "clean_cases", "clean_cases_flagged", "total_executions", "failed_executions",
                "skipped_executions", "precision", "recall", "f1", "false_positive_rate", "severity_weighted_recall",
                "critical_detection_rate", "duplicate_rate", "average_latency_ms", "failure_rate", "cost_per_review",
                "cost_per_true_positive"));
        for (MetricsDto m : r.metrics()) {
            csv.row(java.util.Arrays.asList(r.run().id(), m.provider(), m.synthetic(), m.scope(), m.scopeValue(),
                    m.tp(), m.fp(), m.fn(), m.cleanCases(), m.cleanCasesFlagged(), m.totalExecutions(),
                    m.failedExecutions(), m.skippedExecutions(), m.precision(), m.recall(), m.f1(),
                    m.falsePositiveRate(), m.severityWeightedRecall(), m.criticalDetectionRate(), m.duplicateRate(),
                    m.averageLatencyMs(), m.failureRate(), m.costPerReview(), m.costPerTruePositive()));
        }
        return csv.toString();
    }

    private Report build(Long runId) throws com.fasterxml.jackson.core.JsonProcessingException {
        BenchmarkRunEntity run = runs.findById(runId).orElseThrow(() -> new NotFoundException("Run not found: " + runId));
        Map<Long, ProviderEntity> providerById = providers.findAll().stream()
                .collect(Collectors.toMap(ProviderEntity::getId, Function.identity()));
        Map<Long, String> caseKeyById = new HashMap<>();
        datasetService.caseIds().forEach((key, id) -> caseKeyById.put(id, key));
        Map<String, BenchmarkCaseDefinition> caseDefs = datasetService.dataset().cases().stream()
                .collect(Collectors.toMap(BenchmarkCaseDefinition::id, Function.identity()));

        List<BenchmarkExecutionEntity> execs = executions.findByRunId(runId).stream()
                .sorted(Comparator.comparing((BenchmarkExecutionEntity e) -> providerById.get(e.getProviderId()).getProviderKey())
                        .thenComparing(e -> caseKeyById.get(e.getCaseId()))
                        .thenComparingInt(BenchmarkExecutionEntity::getRepeatIndex))
                .toList();
        Map<Long, List<ReviewFindingEntity>> found = findings
                .findByExecutionIdIn(execs.stream().map(BenchmarkExecutionEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(ReviewFindingEntity::getExecutionId));

        List<ExecutionInfo> execInfos = new ArrayList<>();
        List<FindingRow> falsePositives = new ArrayList<>();
        List<MissedRow> missed = new ArrayList<>();
        List<ErrorRow> errors = new ArrayList<>();
        for (BenchmarkExecutionEntity e : execs) {
            String caseId = caseKeyById.get(e.getCaseId());
            String provider = providerById.get(e.getProviderId()).getProviderKey();
            List<FindingInfo> infos = found.getOrDefault(e.getId(), List.of()).stream()
                    .sorted(Comparator.comparingInt(ReviewFindingEntity::getLineStart).thenComparing(ReviewFindingEntity::getId))
                    .map(f -> new FindingInfo(f.getFilePath(), f.getLineStart(), f.getLineEnd(), f.getCategory(),
                            f.getSeverity(), f.getMessage(), f.getSuggestion(), f.getOutcome(), f.getMatchScore()))
                    .toList();
            execInfos.add(new ExecutionInfo(caseId, provider, e.getRepeatIndex(), e.getStatus(), e.getLatencyMs(),
                    e.getErrorMessage(), infos));
            infos.stream().filter(f -> f.outcome().equals("FALSE_POSITIVE"))
                    .forEach(f -> falsePositives.add(new FindingRow(caseId, provider, e.getRepeatIndex(), f)));

            String status = e.getStatus();
            if (!status.equals("OK") && !status.equals("SKIPPED")) {
                errors.add(new ErrorRow(caseId, provider, e.getRepeatIndex(), status, e.getErrorMessage()));
            }
            if (status.equals("SKIPPED")) {
                continue;
            }
            Set<Long> matched = found.getOrDefault(e.getId(), List.of()).stream()
                    .map(ReviewFindingEntity::getMatchedGroundTruthId).filter(java.util.Objects::nonNull)
                    .collect(Collectors.toCollection(HashSet::new));
            List<Long> gtIds = datasetService.groundTruthIds().getOrDefault(caseId, List.of());
            var expected = caseDefs.get(caseId).expectedFindings();
            for (int i = 0; i < expected.size(); i++) {
                if (status.equals("OK") && i < gtIds.size() && matched.contains(gtIds.get(i))) {
                    continue;
                }
                var x = expected.get(i);
                missed.add(new MissedRow(caseId, provider, e.getRepeatIndex(),
                        status.equals("OK") ? "NOT_DETECTED" : "EXECUTION_" + status, x.lineStart(), x.lineEnd(),
                        x.category().name(), x.severity().name(), x.message()));
            }
        }

        List<MetricsDto> metrics = results.findByRunId(runId).stream()
                .sorted(Comparator.comparing(EvaluationResultEntity::getScope)
                        .thenComparing(EvaluationResultEntity::getScopeValue)
                        .thenComparing(e -> providerById.get(e.getProviderId()).getProviderKey()))
                .map(e -> toMetrics(e, providerById.get(e.getProviderId()))).toList();

        Set<Long> usedProviders = execs.stream().map(BenchmarkExecutionEntity::getProviderId).collect(Collectors.toSet());
        List<ProviderInfo> providerInfos = usedProviders.stream().map(providerById::get)
                .sorted(Comparator.comparing(ProviderEntity::getProviderKey))
                .map(p -> new ProviderInfo(p.getProviderKey(), p.getKind(), p.isSynthetic(),
                        providerFactory.descriptor(p.getProviderKey()).map(ProviderFactory.Descriptor::version).orElse(null)))
                .toList();
        boolean synthetic = providerInfos.stream().anyMatch(ProviderInfo::synthetic);

        Object config = mapper.readValue(run.getConfigJson(), Object.class);
        List<String> warnings = mapper.readValue(run.getWarningsJson(), new TypeReference<List<String>>() {});
        var meta = datasetService.dataset().meta();
        return new Report(ReportModel.FORMAT_VERSION, synthetic, synthetic ? List.of(SYNTHETIC_NOTE) : List.of(),
                new RunInfo(run.getId(), run.getStatus(), run.getCreatedAt(), run.getStartedAt(), run.getFinishedAt(),
                        run.getAppVersion(), run.getConfigHash(), config, warnings),
                new DatasetInfo(meta.name(), meta.version(), run.getDatasetHash(), datasetService.dataset().cases().size()),
                providerInfos, metrics, execInfos, falsePositives, missed, errors);
    }

    private static MetricsDto toMetrics(EvaluationResultEntity e, ProviderEntity p) {
        return new MetricsDto(p.getProviderKey(), p.isSynthetic(), e.getScope(), e.getScopeValue(), e.getTp(), e.getFp(),
                e.getFn(), e.getCleanCases(), e.getCleanCasesFlagged(), e.getTotalExecutions(), e.getFailedExecutions(),
                e.getSkippedExecutions(), e.getPrecisionValue(), e.getRecallValue(), e.getF1Value(),
                e.getFalsePositiveRate(), e.getSeverityWeightedRecall(), e.getCriticalDetectionRate(),
                e.getDuplicateRate(), e.getAvgLatencyMs(), e.getFailureRate(), e.getCostPerReview(),
                e.getCostPerTruePositive(), e.getActionabilityHeuristic(), e.getActionabilityTruePositives());
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
