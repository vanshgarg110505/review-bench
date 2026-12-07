package com.reviewbench.evaluation;

import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.Severity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Scores provider findings against ground truth and assigns them one-to-one (greedy by score,
 * deterministic tie-breaks). A provider finding can never match two defects and vice versa.
 * File path and line proximity (within lineTolerance) are hard gates; the weighted score only
 * ranks candidates that pass them and must reach minScore.
 */
public class FindingMatcher {

    public record Pair(int providerIndex, int truthIndex, double score) {}

    public record MatchOutcome(List<Pair> matches, List<Integer> unmatchedProvider, List<Integer> unmatchedTruth) {}

    private static final Set<String> STOP_WORDS = Set.of("the", "an", "is", "are", "of", "to", "in", "on", "and",
            "or", "this", "that", "it", "be", "for", "with", "may", "can", "could", "should", "not", "no");

    private final MatcherConfig config;

    public FindingMatcher(MatcherConfig config) {
        this.config = config;
    }

    public MatchOutcome match(List<Finding> provider, List<Finding> truth) {
        List<Pair> candidates = new ArrayList<>();
        for (int p = 0; p < provider.size(); p++) {
            for (int t = 0; t < truth.size(); t++) {
                double score = candidateScore(provider.get(p), truth.get(t));
                if (score >= 0) {
                    candidates.add(new Pair(p, t, score));
                }
            }
        }
        candidates.sort(Comparator.comparingDouble(Pair::score).reversed()
                .thenComparingInt(Pair::providerIndex)
                .thenComparingInt(Pair::truthIndex));

        boolean[] usedProvider = new boolean[provider.size()];
        boolean[] usedTruth = new boolean[truth.size()];
        List<Pair> matches = new ArrayList<>();
        for (Pair c : candidates) {
            if (!usedProvider[c.providerIndex()] && !usedTruth[c.truthIndex()]) {
                usedProvider[c.providerIndex()] = true;
                usedTruth[c.truthIndex()] = true;
                matches.add(c);
            }
        }
        return new MatchOutcome(matches, unused(usedProvider), unused(usedTruth));
    }

    /** Score if the pair passes the path/line gates and minScore, otherwise -1. */
    public double candidateScore(Finding p, Finding t) {
        if (!samePath(p.filePath(), t.filePath()) || lineGap(p, t) > config.lineTolerance()) {
            return -1;
        }
        double score = score(p, t);
        return score >= config.minScore() ? score : -1;
    }

    public double score(Finding p, Finding t) {
        return config.categoryWeight() * categoryScore(p.category(), t.category())
                + config.lineWeight() * lineScore(p, t)
                + config.textWeight() * textScore(p, t)
                + config.severityWeight() * severityScore(p.severity(), t.severity());
    }

    static double categoryScore(BugCategory p, BugCategory t) {
        return p == t ? 1.0 : 0.0;
    }

    static int lineGap(Finding p, Finding t) {
        return Math.max(0, Math.max(p.lineStart() - t.lineEnd(), t.lineStart() - p.lineEnd()));
    }

    double lineScore(Finding p, Finding t) {
        int gap = lineGap(p, t);
        if (gap == 0) {
            return 1.0;
        }
        if (gap > config.lineTolerance()) {
            return 0.0;
        }
        return 1.0 - (double) gap / (config.lineTolerance() + 1);
    }

    static double severityScore(Severity p, Severity t) {
        if (p == null || t == null) {
            return 0.5;
        }
        return Math.max(0.0, 1.0 - p.distanceTo(t) / 3.0);
    }

    /** Jaccard similarity over content tokens of message + root cause. */
    static double textScore(Finding p, Finding t) {
        Set<String> a = tokens(p.message() + " " + nullToEmpty(p.rootCause()));
        Set<String> b = tokens(t.message() + " " + nullToEmpty(t.rootCause()));
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        Set<String> intersection = new TreeSet<>(a);
        intersection.retainAll(b);
        Set<String> union = new TreeSet<>(a);
        union.addAll(b);
        return (double) intersection.size() / union.size();
    }

    static boolean samePath(String a, String b) {
        return normalizePath(a).equals(normalizePath(b));
    }

    public static String normalizePath(String path) {
        if (path == null) {
            return "";
        }
        String p = path.trim().replace('\\', '/');
        while (p.startsWith("./")) {
            p = p.substring(2);
        }
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        return p;
    }

    static Set<String> tokens(String text) {
        Set<String> out = new TreeSet<>();
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (raw.length() > 2 && !STOP_WORDS.contains(raw)) {
                out.add(raw);
            }
        }
        return out;
    }

    private static List<Integer> unused(boolean[] used) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < used.length; i++) {
            if (!used[i]) {
                out.add(i);
            }
        }
        return out;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
