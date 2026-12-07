package com.reviewbench.benchmark;

import com.reviewbench.benchmark.entity.BenchmarkExecutionEntity;
import com.reviewbench.benchmark.entity.FindingRatingEntity;
import com.reviewbench.benchmark.entity.ProviderEntity;
import com.reviewbench.benchmark.entity.ReviewFindingEntity;
import com.reviewbench.benchmark.repository.BenchmarkExecutionRepository;
import com.reviewbench.benchmark.repository.BenchmarkRunRepository;
import com.reviewbench.benchmark.repository.FindingRatingRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.benchmark.repository.ReviewFindingRepository;
import com.reviewbench.common.error.NotFoundException;
import com.reviewbench.dataset.DatasetService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Human actionability ratings (0-3 on each of four rubric items). These are qualitative judgements by a named reviewer.
 * They are stored and reported separately from every objective metric and from the automated heuristic, and only the
 * reviewer's self-declared name is recorded: the API key is shared, so it cannot identify a person.
 */
@Service
public class HumanRatingService {

    public static final String NOTE =
            "QUALITATIVE: human judgement by self-declared reviewers (0-3 per rubric item, shown as 0-1). Not an objective "
                    + "metric and not comparable to the automated heuristic. With few ratings or one reviewer it is anecdotal.";

    public record Rating(String reviewer, int specificity, int location, int explanation, int remediation, String notes) {}

    public record QueueItem(Long findingId, String caseId, String provider, int repeat, String outcome, String filePath,
                            int lineStart, int lineEnd, String category, String severity, String message,
                            String suggestion, List<Rating> ratings) {}

    public record Page(List<QueueItem> items, int page, int size, long totalItems, int totalPages) {}

    public record Summary(String provider, boolean synthetic, int findingsRated, int ratings, int reviewers,
                          int findingsWithMultipleReviewers, Double specificity, Double location, Double explanation,
                          Double remediation, Double overall) {}

    public record RunSummary(Long runId, String note, List<Summary> providers) {}

    private final BenchmarkRunRepository runs;
    private final BenchmarkExecutionRepository executions;
    private final ReviewFindingRepository findings;
    private final FindingRatingRepository ratings;
    private final ProviderRepository providers;
    private final DatasetService datasetService;

    public HumanRatingService(BenchmarkRunRepository runs, BenchmarkExecutionRepository executions,
                              ReviewFindingRepository findings, FindingRatingRepository ratings,
                              ProviderRepository providers, DatasetService datasetService) {
        this.runs = runs;
        this.executions = executions;
        this.findings = findings;
        this.ratings = ratings;
        this.providers = providers;
        this.datasetService = datasetService;
    }

    @Transactional(readOnly = true)
    public Page queue(Long runId, String provider, Boolean unratedOnly, int page, int size) {
        runs.findById(runId).orElseThrow(() -> new NotFoundException("Run not found: " + runId));
        Map<Long, ProviderEntity> providerById = providerMap();
        Map<Long, String> caseKeyById = new HashMap<>();
        datasetService.caseIds().forEach((key, id) -> caseKeyById.put(id, key));

        List<BenchmarkExecutionEntity> execs = executions.findByRunId(runId).stream()
                .filter(e -> provider == null || provider.equals(providerById.get(e.getProviderId()).getProviderKey()))
                .toList();
        Map<Long, BenchmarkExecutionEntity> execById = execs.stream()
                .collect(Collectors.toMap(BenchmarkExecutionEntity::getId, Function.identity()));
        List<ReviewFindingEntity> all = findings.findByExecutionIdIn(execById.keySet()).stream()
                .sorted(Comparator.comparing((ReviewFindingEntity f) -> caseKeyById.get(execById.get(f.getExecutionId()).getCaseId()))
                        .thenComparing(f -> providerById.get(execById.get(f.getExecutionId()).getProviderId()).getProviderKey())
                        .thenComparingLong(ReviewFindingEntity::getId))
                .toList();
        Map<Long, List<FindingRatingEntity>> byFinding = ratings
                .findByReviewFindingIdIn(all.stream().map(ReviewFindingEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(FindingRatingEntity::getReviewFindingId));

        List<ReviewFindingEntity> filtered = all.stream()
                .filter(f -> !Boolean.TRUE.equals(unratedOnly) || !byFinding.containsKey(f.getId())).toList();
        int from = (int) Math.min((long) page * size, filtered.size());
        List<QueueItem> items = filtered.subList(from, Math.min(from + size, filtered.size())).stream().map(f -> {
            BenchmarkExecutionEntity e = execById.get(f.getExecutionId());
            return new QueueItem(f.getId(), caseKeyById.get(e.getCaseId()), providerById.get(e.getProviderId()).getProviderKey(),
                    e.getRepeatIndex(), f.getOutcome(), f.getFilePath(), f.getLineStart(), f.getLineEnd(), f.getCategory(),
                    f.getSeverity(), f.getMessage(), f.getSuggestion(),
                    byFinding.getOrDefault(f.getId(), List.of()).stream().map(HumanRatingService::toRating)
                            .sorted(Comparator.comparing(Rating::reviewer)).toList());
        }).toList();
        return new Page(items, page, size, filtered.size(), (int) Math.ceil(filtered.size() / (double) size));
    }

    @Transactional
    public Rating rate(Long findingId, Rating r, String by) {
        if (!findings.existsById(findingId)) {
            throw new NotFoundException("Finding not found: " + findingId);
        }
        FindingRatingEntity e = ratings.findByReviewFindingIdAndReviewer(findingId, r.reviewer().trim())
                .orElseGet(FindingRatingEntity::new);
        e.setReviewFindingId(findingId);
        e.setReviewer(r.reviewer().trim());
        e.setSpecificity(r.specificity());
        e.setLocation(r.location());
        e.setExplanation(r.explanation());
        e.setRemediation(r.remediation());
        e.setNotes(r.notes() == null || r.notes().isBlank() ? null : r.notes().trim());
        if (e.getId() == null) {
            e.setCreatedBy(by);
        }
        return toRating(ratings.save(e));
    }

    @Transactional(readOnly = true)
    public RunSummary summary(Long runId) {
        runs.findById(runId).orElseThrow(() -> new NotFoundException("Run not found: " + runId));
        Map<Long, ProviderEntity> providerById = providerMap();
        Map<Long, BenchmarkExecutionEntity> execById = executions.findByRunId(runId).stream()
                .collect(Collectors.toMap(BenchmarkExecutionEntity::getId, Function.identity()));
        List<ReviewFindingEntity> all = findings.findByExecutionIdIn(execById.keySet());
        Map<Long, ReviewFindingEntity> findingById = all.stream().collect(Collectors.toMap(ReviewFindingEntity::getId, Function.identity()));
        List<FindingRatingEntity> rated = ratings.findByReviewFindingIdIn(findingById.keySet());

        Map<Long, List<FindingRatingEntity>> byProvider = rated.stream().collect(Collectors.groupingBy(
                r -> execById.get(findingById.get(r.getReviewFindingId()).getExecutionId()).getProviderId()));
        List<Summary> out = new ArrayList<>();
        for (var en : byProvider.entrySet()) {
            ProviderEntity p = providerById.get(en.getKey());
            List<FindingRatingEntity> rs = en.getValue();
            Map<Long, Long> perFinding = rs.stream().collect(Collectors.groupingBy(FindingRatingEntity::getReviewFindingId, Collectors.counting()));
            double s = mean(rs, FindingRatingEntity::getSpecificity);
            double l = mean(rs, FindingRatingEntity::getLocation);
            double x = mean(rs, FindingRatingEntity::getExplanation);
            double m = mean(rs, FindingRatingEntity::getRemediation);
            out.add(new Summary(p.getProviderKey(), p.isSynthetic(), perFinding.size(), rs.size(),
                    (int) rs.stream().map(FindingRatingEntity::getReviewer).distinct().count(),
                    (int) perFinding.values().stream().filter(c -> c > 1).count(), s, l, x, m, (s + l + x + m) / 4.0));
        }
        out.sort(Comparator.comparing(Summary::provider));
        return new RunSummary(runId, NOTE, out);
    }

    private static double mean(List<FindingRatingEntity> rs, ToIntFunction<FindingRatingEntity> f) {
        return rs.stream().mapToInt(f).average().orElse(0) / 3.0;
    }

    private static Rating toRating(FindingRatingEntity e) {
        return new Rating(e.getReviewer(), e.getSpecificity(), e.getLocation(), e.getExplanation(), e.getRemediation(), e.getNotes());
    }

    private Map<Long, ProviderEntity> providerMap() {
        return providers.findAll().stream().collect(Collectors.toMap(ProviderEntity::getId, Function.identity()));
    }
}
