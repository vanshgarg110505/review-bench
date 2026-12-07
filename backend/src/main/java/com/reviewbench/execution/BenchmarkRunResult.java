package com.reviewbench.execution;

import com.reviewbench.metrics.ProviderSummary;
import java.time.Instant;
import java.util.List;

public record BenchmarkRunResult(
        BenchmarkConfiguration configuration,
        String datasetName,
        String datasetVersion,
        String datasetHash,
        Instant startedAt,
        Instant finishedAt,
        List<CaseExecution> executions,
        List<ProviderSummary> summaries,
        List<String> warnings) {
}
