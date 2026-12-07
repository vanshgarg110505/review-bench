package com.reviewbench.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.Severity;
import java.util.ArrayList;
import java.util.List;

/**
 * Converts `semgrep --json` output into normalized findings. Category comes from the rule's
 * metadata.reviewbench_category (falling back to OTHER); severity from metadata.reviewbench_severity
 * or semgrep's ERROR/WARNING/INFO. Output is untrusted: text is length-capped and control characters removed.
 */
public final class SemgrepOutputParser {

    private static final int MAX_TEXT = 1000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SemgrepOutputParser() {}

    public static List<Finding> parse(String json, String reportedPath) {
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (Exception e) {
            throw new ProviderException(ProviderException.Kind.MALFORMED, "Semgrep output is not valid JSON", e);
        }
        if (root == null || !root.has("results") || !root.get("results").isArray()) {
            throw new ProviderException(ProviderException.Kind.MALFORMED, "Semgrep output has no 'results' array");
        }
        List<Finding> findings = new ArrayList<>();
        for (JsonNode r : root.get("results")) {
            JsonNode extra = r.path("extra");
            JsonNode meta = extra.path("metadata");
            int start = r.path("start").path("line").asInt(-1);
            int end = r.path("end").path("line").asInt(start);
            if (start < 1) {
                throw new ProviderException(ProviderException.Kind.MALFORMED, "Semgrep result without a valid line");
            }
            findings.add(new Finding(
                    reportedPath, start, end,
                    BugCategory.parseOrOther(meta.path("reviewbench_category").asText(null)),
                    severity(meta, extra.path("severity").asText("")),
                    clean(extra.path("message").asText("")),
                    clean(r.path("check_id").asText("")),
                    meta.hasNonNull("fix") ? clean(meta.get("fix").asText()) : clean(extra.path("fix").asText(""))));
        }
        return findings;
    }

    private static Severity severity(JsonNode meta, String semgrepSeverity) {
        String override = meta.path("reviewbench_severity").asText("");
        if (!override.isBlank()) {
            try {
                return Severity.valueOf(override.trim().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                // fall through to semgrep's own severity
            }
        }
        return switch (semgrepSeverity.toUpperCase()) {
            case "ERROR" -> Severity.HIGH;
            case "WARNING" -> Severity.MEDIUM;
            default -> Severity.LOW;
        };
    }

    static String clean(String s) {
        String t = s.replaceAll("\\p{Cntrl}", " ").trim();
        return t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) : t;
    }
}
