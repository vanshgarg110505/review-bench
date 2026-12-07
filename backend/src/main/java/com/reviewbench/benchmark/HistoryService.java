package com.reviewbench.benchmark;

import com.reviewbench.benchmark.entity.BenchmarkRunEntity;
import com.reviewbench.benchmark.entity.EvaluationResultEntity;
import com.reviewbench.benchmark.entity.ProviderEntity;
import com.reviewbench.benchmark.repository.BenchmarkRunRepository;
import com.reviewbench.benchmark.repository.EvaluationResultRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.common.error.NotFoundException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cross-run analytics. A difference between two runs is only a like-for-like comparison when the dataset content
 * hash and the execution configuration match; otherwise the result carries explicit warnings rather than a bare delta.
 */
@Service
@Transactional(readOnly = true)
public class HistoryService {

    public record Point(Long runId, Instant runAt, String provider, boolean synthetic, String datasetHash,
                        String configHash, Double precision, Double recall, Double f1, Double falsePositiveRate,
                        Double failureRate, Double averageLatencyMs, long failedExecutions, long totalExecutions) {}

    public record History(List<Point> points, boolean mixedDatasets, List<String> warnings) {}

    public record ProviderDelta(String provider, boolean synthetic, boolean inBase, boolean inOther, Double precision,
                                Double recall, Double f1, Double falsePositiveRate, Double failureRate,
                                Double precisionDelta, Double recallDelta, Double f1Delta,
                                Double falsePositiveRateDelta, Double failureRateDelta) {}

    public record ProviderAggregate(String provider, boolean synthetic, String kind, int completedRuns, Long latestRunId,
                                    Double latestF1, Double meanPrecision, Double meanRecall, Double meanF1,
                                    Double bestF1, Double worstF1, Double meanFailureRate, Double meanLatencyMs,
                                    String note) {}

    public record Diff(Long baseRunId, Long otherRunId, boolean comparable, List<String> warnings,
                       List<ProviderDelta> providers) {}

    private final BenchmarkRunRepository runs;
    private final EvaluationResultRepository results;
    private final ProviderRepository providers;

    public HistoryService(BenchmarkRunRepository runs, EvaluationResultRepository results, ProviderRepository providers) {
        this.runs = runs;
        this.results = results;
        this.providers = providers;
    }

    public History history(String providerKey, int limit) {
        Map<Long, ProviderEntity> byId = providerMap();
        List<BenchmarkRunEntity> completed = runs.findAll().stream()
                .filter(r -> r.getStatus().equals("COMPLETED"))
                .sorted(Comparator.comparing(BenchmarkRunEntity::getCreatedAt).reversed().thenComparing(BenchmarkRunEntity::getId))
                .limit(Math.max(1, Math.min(limit, 200))).toList();

        List<Point> points = new ArrayList<>();
        for (BenchmarkRunEntity run : completed) {
            for (EvaluationResultEntity e : results.findByRunId(run.getId())) {
                if (!e.getScope().equals("OVERALL")) {
                    continue;
                }
                ProviderEntity p = byId.get(e.getProviderId());
                if (providerKey != null && !providerKey.equals(p.getProviderKey())) {
                    continue;
                }
                points.add(new Point(run.getId(), run.getFinishedAt() != null ? run.getFinishedAt() : run.getCreatedAt(),
                        p.getProviderKey(), p.isSynthetic(), run.getDatasetHash(), run.getConfigHash(),
                        e.getPrecisionValue(), e.getRecallValue(), e.getF1Value(), e.getFalsePositiveRate(),
                        e.getFailureRate(), e.getAvgLatencyMs(), e.getFailedExecutions(), e.getTotalExecutions()));
            }
        }
        points.sort(Comparator.comparing(Point::runAt).thenComparing(Point::runId).thenComparing(Point::provider));

        boolean mixed = points.stream().map(Point::datasetHash).distinct().count() > 1;
        List<String> warnings = new ArrayList<>();
        if (mixed) {
            warnings.add("Runs span more than one dataset content hash; scores across different datasets are not directly comparable.");
        }
        if (points.stream().map(Point::configHash).distinct().count() > 1) {
            warnings.add("Runs used different execution configurations (case filters, repeats, timeouts); compare with care.");
        }
        return new History(List.copyOf(points), mixed, List.copyOf(warnings));
    }

    /**
     * Per-provider summary across every completed run. Means are unweighted means of per-run scores (each run counts
     * once), skipping runs where the metric is undefined; runs may differ in dataset or configuration, which the note says.
     */
    public List<ProviderAggregate> providerAggregates() {
        Map<Long, ProviderEntity> byId = providerMap();
        Map<Long, BenchmarkRunEntity> completed = runs.findAll().stream().filter(r -> r.getStatus().equals("COMPLETED"))
                .collect(Collectors.toMap(BenchmarkRunEntity::getId, Function.identity()));
        Map<Long, List<EvaluationResultEntity>> perProvider = new java.util.HashMap<>();
        for (Long runId : completed.keySet()) {
            for (EvaluationResultEntity e : results.findByRunId(runId)) {
                if (e.getScope().equals("OVERALL")) {
                    perProvider.computeIfAbsent(e.getProviderId(), k -> new ArrayList<>()).add(e);
                }
            }
        }
        return perProvider.entrySet().stream().map(en -> {
            ProviderEntity p = byId.get(en.getKey());
            List<EvaluationResultEntity> rows = en.getValue().stream().sorted(Comparator.comparing(EvaluationResultEntity::getRunId)).toList();
            EvaluationResultEntity latest = rows.get(rows.size() - 1);
            List<Double> f1s = rows.stream().map(EvaluationResultEntity::getF1Value).filter(java.util.Objects::nonNull).toList();
            boolean mixed = rows.stream().map(r -> completed.get(r.getRunId()).getDatasetHash()).distinct().count() > 1
                    || rows.stream().map(r -> completed.get(r.getRunId()).getConfigHash()).distinct().count() > 1;
            String note = p.isSynthetic() ? "Synthetic provider: scores exercise the pipeline and are not real performance."
                    : null;
            if (mixed) {
                note = (note == null ? "" : note + " ") + "Runs differ in dataset or configuration; the means mix them.";
            }
            return new ProviderAggregate(p.getProviderKey(), p.isSynthetic(), p.getKind(), rows.size(), latest.getRunId(),
                    latest.getF1Value(), mean(rows, EvaluationResultEntity::getPrecisionValue),
                    mean(rows, EvaluationResultEntity::getRecallValue), mean(rows, EvaluationResultEntity::getF1Value),
                    f1s.stream().max(Double::compare).orElse(null), f1s.stream().min(Double::compare).orElse(null),
                    mean(rows, EvaluationResultEntity::getFailureRate), mean(rows, EvaluationResultEntity::getAvgLatencyMs), note);
        }).sorted(Comparator.comparing(ProviderAggregate::provider)).toList();
    }

    private static Double mean(List<EvaluationResultEntity> rows, Function<EvaluationResultEntity, Double> f) {
        return rows.stream().map(f).filter(java.util.Objects::nonNull).mapToDouble(Double::doubleValue).average().isPresent()
                ? rows.stream().map(f).filter(java.util.Objects::nonNull).mapToDouble(Double::doubleValue).average().getAsDouble()
                : null;
    }

    public Diff diff(Long baseId, Long otherId) {
        if (baseId.equals(otherId)) {
            throw new IllegalArgumentException("Choose two different runs to compare");
        }
        BenchmarkRunEntity base = completedRun(baseId);
        BenchmarkRunEntity other = completedRun(otherId);
        Map<Long, ProviderEntity> byId = providerMap();

        List<String> warnings = new ArrayList<>();
        if (!base.getDatasetHash().equals(other.getDatasetHash())) {
            warnings.add("The runs used different dataset content (hash mismatch); the deltas mix dataset changes with provider changes.");
        }
        if (!base.getConfigHash().equals(other.getConfigHash())) {
            warnings.add("The runs used different execution configurations (providers, filters, repeats or timeouts); only compare like for like.");
        }
        if (!base.getAppVersion().equals(other.getAppVersion())) {
            warnings.add("The runs were produced by different application versions (" + base.getAppVersion() + " vs "
                    + other.getAppVersion() + "); evaluation logic may differ.");
        }

        Map<String, EvaluationResultEntity> a = overall(baseId, byId);
        Map<String, EvaluationResultEntity> b = overall(otherId, byId);
        Map<String, ProviderEntity> byKey = byId.values().stream()
                .collect(Collectors.toMap(ProviderEntity::getProviderKey, Function.identity()));

        List<ProviderDelta> deltas = new ArrayList<>();
        for (String key : new java.util.TreeSet<>(union(a.keySet(), b.keySet()))) {
            EvaluationResultEntity x = a.get(key);
            EvaluationResultEntity y = b.get(key);
            deltas.add(new ProviderDelta(key, byKey.get(key).isSynthetic(), x != null, y != null,
                    y == null ? null : y.getPrecisionValue(), y == null ? null : y.getRecallValue(),
                    y == null ? null : y.getF1Value(), y == null ? null : y.getFalsePositiveRate(),
                    y == null ? null : y.getFailureRate(),
                    delta(x, y, EvaluationResultEntity::getPrecisionValue), delta(x, y, EvaluationResultEntity::getRecallValue),
                    delta(x, y, EvaluationResultEntity::getF1Value), delta(x, y, EvaluationResultEntity::getFalsePositiveRate),
                    delta(x, y, EvaluationResultEntity::getFailureRate)));
            if (x == null || y == null) {
                warnings.add("Provider '" + key + "' is only present in " + (x == null ? "the second" : "the first") + " run.");
            }
        }
        return new Diff(baseId, otherId, warnings.stream().noneMatch(w -> !w.startsWith("Provider '")), List.copyOf(warnings),
                List.copyOf(deltas));
    }

    /** other minus base; null when either side is undefined, so an undefined metric never becomes a fake delta. */
    private static Double delta(EvaluationResultEntity base, EvaluationResultEntity other,
                                Function<EvaluationResultEntity, Double> f) {
        if (base == null || other == null) {
            return null;
        }
        Double x = f.apply(base);
        Double y = f.apply(other);
        return x == null || y == null ? null : y - x;
    }

    private BenchmarkRunEntity completedRun(Long id) {
        BenchmarkRunEntity r = runs.findById(id).orElseThrow(() -> new NotFoundException("Run not found: " + id));
        if (!r.getStatus().equals("COMPLETED")) {
            throw new IllegalArgumentException("Run " + id + " is not completed (status: " + r.getStatus() + ")");
        }
        return r;
    }

    private Map<String, EvaluationResultEntity> overall(Long runId, Map<Long, ProviderEntity> byId) {
        Map<String, EvaluationResultEntity> out = new LinkedHashMap<>();
        for (EvaluationResultEntity e : results.findByRunId(runId)) {
            if (e.getScope().equals("OVERALL")) {
                out.put(byId.get(e.getProviderId()).getProviderKey(), e);
            }
        }
        return out;
    }

    private Map<Long, ProviderEntity> providerMap() {
        return providers.findAll().stream().collect(Collectors.toMap(ProviderEntity::getId, Function.identity()));
    }

    private static <T> java.util.Set<T> union(java.util.Set<T> a, java.util.Set<T> b) {
        java.util.Set<T> s = new java.util.HashSet<>(a);
        s.addAll(b);
        return s;
    }
}
