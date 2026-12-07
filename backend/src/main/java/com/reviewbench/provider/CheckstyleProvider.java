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
import org.w3c.dom.NodeList;

/**
 * Checkstyle in the sandbox. Checkstyle is mainly a style and hygiene tool: with the curated bug-oriented configuration
 * it will find few real defects, and most of its checks map to {@code OTHER} or low severities.
 */
public class CheckstyleProvider extends SandboxedJavaTool {

    private static final Properties MAPPING = loadMapping("/provider-mappings/checkstyle.properties");

    public CheckstyleProvider(Settings settings, ProcessRunner runner) {
        super(settings, runner);
    }

    @Override
    public String getProviderName() {
        return "local-checkstyle";
    }

    @Override
    protected String toolName() {
        return "checkstyle";
    }

    @Override
    protected List<Finding> parse(String stdout, String reportedPath) {
        Document doc = XmlSupport.parse(stdout);
        if (!"checkstyle".equals(doc.getDocumentElement().getTagName())) {
            throw new ProviderException(Kind.MALFORMED, "Checkstyle output has an unexpected root element");
        }
        List<Finding> findings = new ArrayList<>();
        NodeList errors = doc.getElementsByTagName("error");
        for (int i = 0; i < errors.getLength(); i++) {
            Element e = (Element) errors.item(i);
            int line = parseLine(e.getAttribute("line"));
            String source = e.getAttribute("source");
            Mapped mapped = lookup(MAPPING, source, Severity.LOW);
            String check = source.substring(source.lastIndexOf('.') + 1).replaceFirst("Check$", "");
            findings.add(new Finding(reportedPath, line, line, mapped.category(), mapped.severity(),
                    clean(e.getAttribute("message")), clean("Checkstyle rule " + check), null));
        }
        return findings;
    }

    private static int parseLine(String raw) {
        try {
            int v = Integer.parseInt(raw);
            if (v >= 1 && v <= 1_000_000) {
                return v;
            }
        } catch (NumberFormatException ignored) {
            // falls through
        }
        throw new ProviderException(Kind.MALFORMED, "Checkstyle reported an invalid line number");
    }
}
