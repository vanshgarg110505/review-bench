package com.reviewbench.benchmark.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;

public final class Dtos {

    private Dtos() {}

    public record RunRequest(
            @NotEmpty @Size(max = 20) List<@Pattern(regexp = "[A-Za-z0-9._-]{1,64}") String> providers,
            @Size(max = 50) Set<@Pattern(regexp = "[A-Z_]{1,48}") String> categories,
            @Size(max = 20) Set<@Pattern(regexp = "[a-z]{1,32}") String> languages,
            @Size(max = 500) Set<@Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String> caseIds,
            @Min(1) @Max(20) Integer repeats,
            @Min(1) @Max(32) Integer parallelism,
            @Min(1) @Max(1800) Integer timeoutSeconds) {}

    public record RunCreated(Long id, String status) {}

    public record ProviderDto(String key, String displayName, String kind, boolean synthetic, String version) {}

    public record DatasetDto(Long id, String name, String version, String contentHash, long caseCount, long cleanCount) {}

    public record CaseSummaryDto(String id, String language, String category, String severity, boolean clean,
                                 String description, String filePath, int expectedFindingCount) {}

    public record ExpectedFindingDto(int lineStart, int lineEnd, String category, String severity, String message,
                                     String rootCause, String remediation) {}

    public record CaseDetailDto(String id, String language, String category, String severity, boolean clean,
                                String description, String filePath, String originalCode, String modifiedCode,
                                String gitDiff, String explanation, String remediation, String verifiedBy,
                                String verifiedAt, List<ExpectedFindingDto> expectedFindings) {}

    public record RunDto(Long id, String status, Instant createdAt, Instant startedAt, Instant finishedAt,
                         String datasetName, String datasetVersion, String datasetHash, String appVersion,
                         String configHash, Object configuration, int totalExecutions, int completedExecutions,
                         String errorMessage, List<String> warnings, boolean synthetic) {}

    public record MetricsDto(String provider, boolean synthetic, String scope, String scopeValue, long tp, long fp,
                             long fn, long cleanCases, long cleanCasesFlagged, long totalExecutions,
                             long failedExecutions, long skippedExecutions, Double precision, Double recall,
                             Double f1, Double falsePositiveRate, Double severityWeightedRecall,
                             Double criticalDetectionRate, Double duplicateRate, Double averageLatencyMs,
                             Double failureRate, Double costPerReview, Double costPerTruePositive,
                             Double actionabilityHeuristic, Double actionabilityTruePositives) {}

    public record VarianceDto(String provider, boolean synthetic, int repeats, String note,
                              com.reviewbench.metrics.RepeatStats precision, com.reviewbench.metrics.RepeatStats recall,
                              com.reviewbench.metrics.RepeatStats f1, com.reviewbench.metrics.RepeatStats falsePositiveRate,
                              com.reviewbench.metrics.RepeatStats failureRate,
                              com.reviewbench.metrics.RepeatStats averageLatencyMs) {}

    public record FindingDto(String filePath, int lineStart, int lineEnd, String category, String severity,
                             String message, String suggestion, String outcome, Double matchScore) {}

    public record ExecutionDto(Long id, String caseId, String provider, int repeatIndex, String status, long latencyMs,
                               String errorMessage, List<FindingDto> findings) {}

    public record ComparisonDto(Long runId, boolean containsSyntheticProviders, String note,
                                List<MetricsDto> leaderboard) {}

    public record OverviewDto(long totalRuns, long completedRuns, long providersEvaluated, long datasetCases,
                              long cleanCases, Double averagePrecision, Double averageRecall, Double averageF1,
                              Double providerFailureRate, boolean includesSynthetic, Long latestRunId) {}

    public record PageDto<T>(List<T> items, int page, int size, long totalItems, int totalPages) {}
}
