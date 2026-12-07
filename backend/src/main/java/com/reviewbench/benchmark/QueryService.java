package com.reviewbench.benchmark;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reviewbench.benchmark.dto.Dtos.*;
import com.reviewbench.benchmark.entity.BenchmarkCaseEntity;
import com.reviewbench.benchmark.entity.BenchmarkExecutionEntity;
import com.reviewbench.benchmark.entity.BenchmarkRunEntity;
import com.reviewbench.benchmark.entity.EvaluationResultEntity;
import com.reviewbench.benchmark.entity.GroundTruthFindingEntity;
import com.reviewbench.benchmark.entity.ProviderEntity;
import com.reviewbench.benchmark.entity.ReviewFindingEntity;
import com.reviewbench.benchmark.repository.BenchmarkCaseRepository;
import com.reviewbench.benchmark.repository.BenchmarkExecutionRepository;
import com.reviewbench.benchmark.repository.BenchmarkRunRepository;
import com.reviewbench.benchmark.repository.EvaluationResultRepository;
import com.reviewbench.benchmark.repository.GroundTruthFindingRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.benchmark.repository.ReviewFindingRepository;
import com.reviewbench.common.error.NotFoundException;
import com.reviewbench.dataset.DatasetService;
import com.reviewbench.provider.ProviderFactory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side of the API. Results shown here come only from persisted runs; nothing is computed or invented. */
@Service
@Transactional(readOnly = true)
public class QueryService {

    static final String SYNTHETIC_NOTE =
            "Contains SYNTHETIC mock providers. Their numbers exercise the pipeline and say nothing about real tools.";

    private final DatasetService datasetService;
    private final ProviderFactory providerFactory;
    private final BenchmarkCaseRepository cases;
    private final GroundTruthFindingRepository truths;
    private final BenchmarkRunRepository runs;
    private final BenchmarkExecutionRepository executions;
    private final ReviewFindingRepository findings;
    private final EvaluationResultRepository results;
    private final ProviderRepository providers;
    private final ObjectMapper mapper;

    public QueryService(DatasetService datasetService, ProviderFactory providerFactory, BenchmarkCaseRepository cases,
                        GroundTruthFindingRepository truths, BenchmarkRunRepository runs,
                        BenchmarkExecutionRepository executions, ReviewFindingRepository findings,
                        EvaluationResultRepository results, ProviderRepository providers, ObjectMapper mapper) {
        this.datasetService = datasetService;
        this.providerFactory = providerFactory;
        this.cases = cases;
        this.truths = truths;
        this.runs = runs;
        this.executions = executions;
        this.findings = findings;
        this.results = results;
        this.providers = providers;
        this.mapper = mapper;
    }

    public List<ProviderDto> providers() {
        return providerFactory.descriptors().stream()
                .map(d -> new ProviderDto(d.key(), d.displayName(), d.kind(), d.synthetic(), d.version())).toList();
    }

    public List<DatasetDto> datasets() {
        var ds = datasetService.dataset();
        long clean = ds.cases().stream().filter(c -> c.clean()).count();
        return List.of(new DatasetDto(datasetService.datasetId(), ds.meta().name(), ds.meta().version(),
                ds.contentHash(), ds.cases().size(), clean));
    }

    public PageDto<CaseSummaryDto> cases(Long datasetId, String language, String category, String severity,
                                         Boolean clean, Pageable pageable) {
        requireDataset(datasetId);
        var all = datasetService.dataset().cases().stream()
                .filter(c -> language == null || c.language().equalsIgnoreCase(language))
                .filter(c -> category == null || c.category().name().equalsIgnoreCase(category))
                .filter(c -> severity == null || c.severity().name().equalsIgnoreCase(severity))
                .filter(c -> clean == null || c.clean() == clean)
                .map(c -> new CaseSummaryDto(c.id(), c.language(), c.category().name(), c.severity().name(), c.clean(),
                        c.description(), c.filePath(), c.expectedFindings().size()))
                .toList();
        int from = (int) Math.min((long) pageable.getPageNumber() * pageable.getPageSize(), all.size());
        int to = Math.min(from + pageable.getPageSize(), all.size());
        return new PageDto<>(all.subList(from, to), pageable.getPageNumber(), pageable.getPageSize(), all.size(),
                (int) Math.ceil(all.size() / (double) pageable.getPageSize()));
    }

    public CaseDetailDto caseDetail(Long datasetId, String caseKey) {
        requireDataset(datasetId);
        var c = datasetService.dataset().cases().stream().filter(x -> x.id().equals(caseKey)).findFirst()
                .orElseThrow(() -> new NotFoundException("Case not found: " + caseKey));
        var expected = c.expectedFindings().stream().map(e -> new ExpectedFindingDto(e.lineStart(), e.lineEnd(),
                e.category().name(), e.severity().name(), e.message(), e.rootCause(), e.remediation())).toList();
        return new CaseDetailDto(c.id(), c.language(), c.category().name(), c.severity().name(), c.clean(),
                c.description(), c.filePath(), c.originalCode(), c.modifiedCode(), c.gitDiff(), c.explanation(),
                c.remediation(), c.verifiedBy(), c.verifiedAt(), expected);
    }

    public PageDto<RunDto> runs(Pageable pageable) {
        Page<BenchmarkRunEntity> page = runs.findAllByOrderByCreatedAtDesc(pageable);
        Map<Long, Boolean> synthetic = syntheticByRun(page.getContent().stream().map(BenchmarkRunEntity::getId).toList());
        return new PageDto<>(page.getContent().stream().map(r -> toRunDto(r, synthetic.getOrDefault(r.getId(), false))).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    public RunDto run(Long id) {
        BenchmarkRunEntity r = runs.findById(id).orElseThrow(() -> new NotFoundException("Run not found: " + id));
        return toRunDto(r, syntheticByRun(List.of(id)).getOrDefault(id, false));
    }

    public List<MetricsDto> metrics(Long runId, String scope) {
        run(runId);
        Map<Long, ProviderEntity> byId = providers.findAll().stream()
                .collect(Collectors.toMap(ProviderEntity::getId, Function.identity()));
        return results.findByRunId(runId).stream()
                .filter(e -> scope == null || e.getScope().equalsIgnoreCase(scope))
                .map(e -> toMetrics(e, byId.get(e.getProviderId())))
                .sorted(Comparator.comparing(MetricsDto::scope).thenComparing(MetricsDto::scopeValue)
                        .thenComparing(MetricsDto::provider))
                .toList();
    }

    /** Spread of each metric across the repeats of one run. Needs a run with repeats > 1. */
    public List<VarianceDto> variance(Long runId) {
        run(runId);
        Map<Long, ProviderEntity> byId = providers.findAll().stream()
                .collect(Collectors.toMap(ProviderEntity::getId, Function.identity()));
        Map<Long, List<EvaluationResultEntity>> perProvider = results.findByRunId(runId).stream()
                .filter(e -> e.getScope().equals("REPEAT"))
                .collect(Collectors.groupingBy(EvaluationResultEntity::getProviderId));
        return perProvider.entrySet().stream().map(en -> {
            ProviderEntity p = byId.get(en.getKey());
            List<EvaluationResultEntity> rows = en.getValue();
            String note = p.isSynthetic()
                    ? "Synthetic provider: mock scenarios are deterministic, so repeats are expected to be identical."
                    : null;
            return new VarianceDto(p.getProviderKey(), p.isSynthetic(), rows.size(), note,
                    com.reviewbench.metrics.RepeatStats.of(rows.stream().map(EvaluationResultEntity::getPrecisionValue).toList()),
                    com.reviewbench.metrics.RepeatStats.of(rows.stream().map(EvaluationResultEntity::getRecallValue).toList()),
                    com.reviewbench.metrics.RepeatStats.of(rows.stream().map(EvaluationResultEntity::getF1Value).toList()),
                    com.reviewbench.metrics.RepeatStats.of(rows.stream().map(EvaluationResultEntity::getFalsePositiveRate).toList()),
                    com.reviewbench.metrics.RepeatStats.of(rows.stream().map(EvaluationResultEntity::getFailureRate).toList()),
                    com.reviewbench.metrics.RepeatStats.of(rows.stream().map(EvaluationResultEntity::getAvgLatencyMs).toList()));
        }).sorted(Comparator.comparing(VarianceDto::provider)).toList();
    }

    public ComparisonDto comparison(Long runId) {
        List<MetricsDto> overall = metrics(runId, "OVERALL").stream()
                .sorted(Comparator.comparing((MetricsDto m) -> m.f1() == null ? -1.0 : m.f1()).reversed()
                        .thenComparing(MetricsDto::provider))
                .toList();
        boolean synthetic = overall.stream().anyMatch(MetricsDto::synthetic);
        return new ComparisonDto(runId, synthetic, synthetic ? SYNTHETIC_NOTE : null, overall);
    }

    public PageDto<ExecutionDto> executions(Long runId, String provider, String status, Pageable pageable) {
        run(runId);
        Map<Long, ProviderEntity> providerById = providers.findAll().stream()
                .collect(Collectors.toMap(ProviderEntity::getId, Function.identity()));
        Map<Long, String> caseKeyById = new HashMap<>();
        datasetService.caseIds().forEach((key, id) -> caseKeyById.put(id, key));

        List<BenchmarkExecutionEntity> all = executions.findByRunId(runId).stream()
                .filter(e -> provider == null || provider.equals(providerById.get(e.getProviderId()).getProviderKey()))
                .filter(e -> status == null || e.getStatus().equalsIgnoreCase(status))
                .sorted(Comparator.comparing((BenchmarkExecutionEntity e) -> caseKeyById.get(e.getCaseId()))
                        .thenComparing(e -> providerById.get(e.getProviderId()).getProviderKey())
                        .thenComparingInt(BenchmarkExecutionEntity::getRepeatIndex))
                .toList();
        int from = (int) Math.min((long) pageable.getPageNumber() * pageable.getPageSize(), all.size());
        List<BenchmarkExecutionEntity> slice = all.subList(from, Math.min(from + pageable.getPageSize(), all.size()));

        Map<Long, List<ReviewFindingEntity>> found = findings
                .findByExecutionIdIn(slice.stream().map(BenchmarkExecutionEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(ReviewFindingEntity::getExecutionId));
        List<ExecutionDto> items = slice.stream().map(e -> new ExecutionDto(e.getId(), caseKeyById.get(e.getCaseId()),
                providerById.get(e.getProviderId()).getProviderKey(), e.getRepeatIndex(), e.getStatus(),
                e.getLatencyMs(), e.getErrorMessage(),
                found.getOrDefault(e.getId(), List.of()).stream().map(QueryService::toFinding).toList())).toList();
        return new PageDto<>(items, pageable.getPageNumber(), pageable.getPageSize(), all.size(),
                (int) Math.ceil(all.size() / (double) pageable.getPageSize()));
    }

    public OverviewDto overview() {
        List<BenchmarkRunEntity> all = runs.findAll();
        List<BenchmarkRunEntity> completed = all.stream().filter(r -> r.getStatus().equals("COMPLETED")).toList();
        Map<Long, ProviderEntity> byId = providers.findAll().stream()
                .collect(Collectors.toMap(ProviderEntity::getId, Function.identity()));
        List<EvaluationResultEntity> overall = new ArrayList<>();
        for (BenchmarkRunEntity r : completed) {
            results.findByRunId(r.getId()).stream().filter(e -> e.getScope().equals("OVERALL")).forEach(overall::add);
        }
        long evaluated = overall.stream().map(EvaluationResultEntity::getProviderId).distinct().count();
        long failed = overall.stream().mapToLong(EvaluationResultEntity::getFailedExecutions).sum();
        long scored = overall.stream().mapToLong(e -> e.getTotalExecutions() - e.getSkippedExecutions()).sum();
        boolean synthetic = overall.stream().anyMatch(e -> byId.get(e.getProviderId()).isSynthetic());
        var ds = datasetService.dataset();
        return new OverviewDto(all.size(), completed.size(), evaluated, ds.cases().size(),
                ds.cases().stream().filter(c -> c.clean()).count(),
                mean(overall, EvaluationResultEntity::getPrecisionValue),
                mean(overall, EvaluationResultEntity::getRecallValue),
                mean(overall, EvaluationResultEntity::getF1Value),
                scored == 0 ? null : (double) failed / scored, synthetic,
                completed.stream().map(BenchmarkRunEntity::getId).max(Long::compare).orElse(null));
    }

    private static Double mean(List<EvaluationResultEntity> rows, Function<EvaluationResultEntity, Double> f) {
        OptionalDouble avg = rows.stream().map(f).filter(v -> v != null).mapToDouble(Double::doubleValue).average();
        return avg.isPresent() ? avg.getAsDouble() : null;
    }

    private void requireDataset(Long datasetId) {
        if (!datasetService.datasetId().equals(datasetId)) {
            throw new NotFoundException("Dataset not found: " + datasetId);
        }
    }

    private Map<Long, Boolean> syntheticByRun(List<Long> runIds) {
        Map<Long, ProviderEntity> byId = providers.findAll().stream()
                .collect(Collectors.toMap(ProviderEntity::getId, Function.identity()));
        Map<Long, Boolean> out = new HashMap<>();
        for (Long id : runIds) {
            out.put(id, results.findByRunId(id).stream().anyMatch(e -> byId.get(e.getProviderId()).isSynthetic()));
        }
        return out;
    }

    private RunDto toRunDto(BenchmarkRunEntity r, boolean synthetic) {
        var ds = datasetService.dataset().meta();
        Object config;
        List<String> warnings;
        try {
            config = mapper.readValue(r.getConfigJson(), Object.class);
            warnings = mapper.readValue(r.getWarningsJson(), new TypeReference<List<String>>() {});
        } catch (Exception e) {
            config = null;
            warnings = List.of();
        }
        return new RunDto(r.getId(), r.getStatus(), r.getCreatedAt(), r.getStartedAt(), r.getFinishedAt(),
                ds.name(), ds.version(), r.getDatasetHash(), r.getAppVersion(), r.getConfigHash(), config,
                r.getTotalExecutions(), r.getCompletedExecutions(), r.getErrorMessage(), warnings, synthetic);
    }

    private static MetricsDto toMetrics(EvaluationResultEntity e, ProviderEntity p) {
        return new MetricsDto(p.getProviderKey(), p.isSynthetic(), e.getScope(), e.getScopeValue(), e.getTp(), e.getFp(),
                e.getFn(), e.getCleanCases(), e.getCleanCasesFlagged(), e.getTotalExecutions(),
                e.getFailedExecutions(), e.getSkippedExecutions(), e.getPrecisionValue(), e.getRecallValue(),
                e.getF1Value(), e.getFalsePositiveRate(), e.getSeverityWeightedRecall(), e.getCriticalDetectionRate(),
                e.getDuplicateRate(), e.getAvgLatencyMs(), e.getFailureRate(), e.getCostPerReview(),
                e.getCostPerTruePositive(), e.getActionabilityHeuristic(), e.getActionabilityTruePositives());
    }

    private static FindingDto toFinding(ReviewFindingEntity f) {
        return new FindingDto(f.getFilePath(), f.getLineStart(), f.getLineEnd(), f.getCategory(), f.getSeverity(),
                f.getMessage(), f.getSuggestion(), f.getOutcome(), f.getMatchScore());
    }
}
