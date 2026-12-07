package com.reviewbench.provider;

import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.error.ProviderException.Kind;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.Severity;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * SpotBugs (with the FindSecBugs plugin) in the sandbox. SpotBugs analyzes bytecode, so each file is compiled with plain
 * javac and no classpath. Files that reference unavailable types do not compile; those executions are reported as
 * {@code NOT_ANALYZED} (a failure that is counted), never as "no findings".
 */
public class SpotBugsProvider extends SandboxedJavaTool {

    private static final Properties MAPPING = loadMapping("/provider-mappings/spotbugs.properties");

    public SpotBugsProvider(Settings settings, ProcessRunner runner) {
        super(settings, runner);
    }

    @Override
    public String getProviderName() {
        return "local-spotbugs";
    }

    @Override
    protected String toolName() {
        return "spotbugs";
    }

    @Override
    protected List<Finding> parse(String stdout, String reportedPath) {
        Document doc = XmlSupport.parse(stdout);
        String root = doc.getDocumentElement().getTagName();
        if (root.equals("ReviewBenchStatus")) {
            throw new ProviderException(Kind.NOT_ANALYZED, "spotbugs could not analyze this file: "
                    + clean(doc.getDocumentElement().getAttribute("reason")));
        }
        if (!root.equals("BugCollection")) {
            throw new ProviderException(Kind.MALFORMED, "SpotBugs output has an unexpected root element");
        }
        List<Finding> findings = new ArrayList<>();
        for (Node n = doc.getDocumentElement().getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals("BugInstance")) {
                findings.add(toFinding(e, reportedPath));
            }
        }
        return findings;
    }

    private Finding toFinding(Element bug, String reportedPath) {
        String type = bug.getAttribute("type");
        if (type.isBlank()) {
            throw new ProviderException(Kind.MALFORMED, "A SpotBugs BugInstance has no type");
        }
        Mapped mapped = lookup(MAPPING, type, severityFromPriority(bug.getAttribute("priority")));
        int[] lines = lines(bug);
        String message = text(bug, "LongMessage");
        if (message.isBlank()) {
            message = text(bug, "ShortMessage");
        }
        return new Finding(reportedPath, lines[0], lines[1], mapped.category(), mapped.severity(), clean(message),
                clean("SpotBugs pattern " + type), null);
    }

    /** Best location: the BugInstance's own first-level SourceLine, then its Method's, then its Class's, else line 1. */
    private static int[] lines(Element bug) {
        Element direct = null;
        Element method = null;
        Element cls = null;
        for (Node n = bug.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element e)) {
                continue;
            }
            switch (e.getTagName()) {
                case "SourceLine" -> direct = direct == null ? e : direct;
                case "Method" -> method = method == null ? firstSourceLine(e) : method;
                case "Class" -> cls = cls == null ? firstSourceLine(e) : cls;
                default -> { }
            }
        }
        for (Element candidate : new Element[] {direct, method, cls}) {
            if (candidate != null && candidate.hasAttribute("start")) {
                try {
                    int start = Integer.parseInt(candidate.getAttribute("start"));
                    int end = candidate.hasAttribute("end") ? Integer.parseInt(candidate.getAttribute("end")) : start;
                    if (start >= 1 && end >= start && end <= 1_000_000) {
                        return new int[] {start, end};
                    }
                } catch (NumberFormatException ignored) {
                    // try the next candidate
                }
            }
        }
        return new int[] {1, 1};
    }

    private static Element firstSourceLine(Element parent) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals("SourceLine")) {
                return e;
            }
        }
        return null;
    }

    private static String text(Element parent, String tag) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(tag)) {
                return e.getTextContent();
            }
        }
        return "";
    }

    private static Severity severityFromPriority(String priority) {
        return switch (priority) {
            case "1" -> Severity.HIGH;
            case "2" -> Severity.MEDIUM;
            default -> Severity.LOW;
        };
    }
}
