package com.reviewbench.metrics;

import com.reviewbench.common.model.Finding;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Automated, transparent actionability heuristic. It is NOT a human or model judgement; it only measures whether a
 * finding contains the ingredients a developer needs to act on it. Each component is in [0, 1] and the finding score is
 * their plain mean:
 *
 * <ul>
 *   <li><b>specificity</b>: 1 if the message is at least 8 words and names something concrete in the code (a
 *       backticked term, camelCase/snake_case identifier or call); 0.5 if long enough but generic; 0 if short, or generic
 *       boilerplate without a concrete reference.</li>
 *   <li><b>location</b>: for a matched finding, 1 when its lines overlap the real defect, decaying linearly to 0 at the
 *       line tolerance. A finding matching no verified defect scores 0: it points at nothing real.</li>
 *   <li><b>explanation</b>: 1 if a root cause of at least 5 words is given; 0.5 if the message alone is at least 12 words;
 *       else 0.</li>
 *   <li><b>remediation</b>: 0 with no suggestion; 0.25 for a very short one; 0.5 for 4+ words; 1 for 4+ words that contain
 *       an action verb (use, replace, add, check, validate, close, ...).</li>
 * </ul>
 *
 * Text components can be gamed by verbose output, which is why the score is only reported alongside, and never merged
 * into, the objective metrics.
 */
public final class ActionabilityScorer {

    public static final int LINE_TOLERANCE = 5;

    public record Score(double specificity, double location, double explanation, double remediation) {
        public double total() {
            return (specificity + location + explanation + remediation) / 4.0;
        }
    }

    private static final Pattern CODE_LIKE = Pattern.compile(
            "`[^`]+`|\\b[a-z]+[A-Z][A-Za-z0-9]*\\b|\\b[A-Za-z0-9]+_[A-Za-z0-9_]+\\b|\\b[A-Za-z_][A-Za-z0-9_.]*\\(");
    private static final Pattern GENERIC = Pattern.compile(
            "\\b(consider|might want|could improve|improve readability|best practice|code smell|looks off)\\b");
    private static final Pattern ACTION_VERB = Pattern.compile(
            "\\b(use|replace|add|check|validate|close|wrap|avoid|remove|move|guard|escape|sanitize|synchronize|"
                    + "lock|limit|bound|handle|catch|log|release|parameterize|reject|return|call|set|make|declare|"
                    + "initialize|compare|throw|cache|batch|encode|restrict)\\b");

    private ActionabilityScorer() {}

    public static Score forTruePositive(Finding provided, Finding expected) {
        return new Score(specificity(provided), location(provided, expected), explanation(provided), remediation(provided));
    }

    public static Score forFalsePositive(Finding provided) {
        return new Score(specificity(provided), 0.0, explanation(provided), remediation(provided));
    }

    static double specificity(Finding f) {
        String message = nz(f.message());
        if (words(message) < 8) {
            return 0.0;
        }
        boolean concrete = CODE_LIKE.matcher(message).find();
        if (concrete) {
            return 1.0;
        }
        return GENERIC.matcher(message.toLowerCase(Locale.ROOT)).find() ? 0.0 : 0.5;
    }

    static double location(Finding provided, Finding expected) {
        int gap = Math.max(0, Math.max(provided.lineStart() - expected.lineEnd(), expected.lineStart() - provided.lineEnd()));
        if (gap == 0) {
            return 1.0;
        }
        if (gap > LINE_TOLERANCE) {
            return 0.0;
        }
        return 1.0 - (double) gap / (LINE_TOLERANCE + 1);
    }

    static double explanation(Finding f) {
        if (words(nz(f.rootCause())) >= 5) {
            return 1.0;
        }
        return words(nz(f.message())) >= 12 ? 0.5 : 0.0;
    }

    static double remediation(Finding f) {
        String s = nz(f.suggestion());
        int w = words(s);
        if (w == 0) {
            return 0.0;
        }
        if (w < 4) {
            return 0.25;
        }
        return ACTION_VERB.matcher(s.toLowerCase(Locale.ROOT)).find() ? 1.0 : 0.5;
    }

    private static int words(String s) {
        String t = s.trim();
        return t.isEmpty() ? 0 : t.split("\\s+").length;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
