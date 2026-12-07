package com.reviewbench.reporting;

import com.reviewbench.benchmark.dto.Dtos.MetricsDto;
import java.time.Instant;
import java.util.List;

/** Shape of the downloadable JSON report. Contains no generation timestamp so the payload (and checksum) is reproducible. */
public final class ReportModel {

    private ReportModel() {}

    public static final String FORMAT_VERSION = "1";

    public record Report(String formatVersion, boolean containsSyntheticProviders, List<String> notes, RunInfo run,
                         DatasetInfo dataset, List<ProviderInfo> providers, List<MetricsDto> metrics,
                         List<ExecutionInfo> executions, List<FindingRow> falsePositives,
                         List<MissedRow> falseNegatives, List<ErrorRow> errors) {}

    public record RunInfo(Long id, String status, Instant createdAt, Instant startedAt, Instant finishedAt,
                          String appVersion, String configHash, Object configuration, List<String> warnings) {}

    public record DatasetInfo(String name, String version, String contentHash, int caseCount) {}

    public record ProviderInfo(String key, String kind, boolean synthetic, String version) {}

    public record FindingInfo(String filePath, int lineStart, int lineEnd, String category, String severity,
                              String message, String suggestion, String outcome, Double matchScore) {}

    public record ExecutionInfo(String caseId, String provider, int repeat, String status, long latencyMs,
                                String error, List<FindingInfo> findings) {}

    public record FindingRow(String caseId, String provider, int repeat, FindingInfo finding) {}

    public record MissedRow(String caseId, String provider, int repeat, String reason, int lineStart, int lineEnd,
                            String category, String severity, String message) {}

    public record ErrorRow(String caseId, String provider, int repeat, String status, String message) {}
}
