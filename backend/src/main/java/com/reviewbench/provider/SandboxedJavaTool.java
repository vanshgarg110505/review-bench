package com.reviewbench.provider;

import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.error.ProviderException.Kind;
import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.ProviderCapabilities;
import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.common.model.Severity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs a Java static-analysis tool in a throwaway Docker container (no network, read-only root, all capabilities
 * dropped, non-root, resource limits, hard timeout) over the single modified source file. The code is only read by the
 * tool, never executed by us. Subclasses supply the image and parse the tool's XML.
 *
 * <p>Entrypoint contract (see providers/&lt;tool&gt;/README.md): exit 0 means the tool ran; exit 3 means the input could
 * not be analyzed and is reported as {@link Kind#NOT_ANALYZED}, never as a clean pass; anything else is a tool failure.
 */
public abstract class SandboxedJavaTool implements CodeReviewProvider {

    private static final Logger log = LoggerFactory.getLogger(SandboxedJavaTool.class);
    static final int EXIT_NOT_ANALYZED = 3;
    private static final int MAX_TEXT = 1000;

    public record Settings(String dockerBinary, String image, Path workspaceRoot, Duration timeout, String memory,
                           String cpus) {}

    /** Category and default severity for one tool rule. */
    public record Mapped(BugCategory category, Severity severity) {}

    protected final Settings settings;
    private final ProcessRunner runner;

    protected SandboxedJavaTool(Settings settings, ProcessRunner runner) {
        this.settings = settings;
        this.runner = runner;
    }

    protected abstract String toolName();

    /** Parses the tool's stdout (exit 0). Must throw {@link Kind#MALFORMED} on anything unexpected. */
    protected abstract List<Finding> parse(String stdout, String reportedPath);

    @Override
    public ProviderCapabilities getCapabilities() {
        return new ProviderCapabilities(Set.of("java"), false, false, true, toolName() + "-docker:" + settings.image());
    }

    @Override
    public ReviewResult review(CodeChange change) {
        Path dir = null;
        try {
            Files.createDirectories(settings.workspaceRoot());
            dir = Files.createTempDirectory(settings.workspaceRoot(), "scan-");
            Path file = LocalStaticAnalysisProvider.resolveInside(dir, change.filePath());
            if (!file.getFileName().toString().endsWith(".java")) {
                throw new ProviderException(Kind.ERROR, "Not a Java source file: " + change.filePath());
            }
            Files.createDirectories(file.getParent());
            Files.writeString(file, change.modifiedCode(), StandardCharsets.UTF_8);

            String containerPath = "/src/" + dir.relativize(file).toString().replace('\\', '/');
            ProcessRunner.Result result = runner.run(command(dir, containerPath), settings.timeout());
            if (result.timedOut()) {
                throw new ProviderException(Kind.ERROR, toolName() + " timed out after " + settings.timeout());
            }
            if (result.exitCode() == EXIT_NOT_ANALYZED) {
                throw new ProviderException(Kind.NOT_ANALYZED, toolName() + " could not analyze this file: "
                        + notAnalyzedReason(result.stdout()));
            }
            if (result.exitCode() != 0) {
                log.warn("{} container exited {}: {}", toolName(), result.exitCode(), truncate(result.stderr(), 500));
                boolean noDocker = result.stderr().contains("Cannot connect") || result.stderr().contains("Unable to find image");
                throw new ProviderException(noDocker ? Kind.UNAVAILABLE : Kind.ERROR,
                        toolName() + " failed with exit code " + result.exitCode() + ": " + truncate(result.stderr(), 500));
            }
            List<Finding> findings = parse(result.stdout(), change.filePath());
            return new ReviewResult(findings, null, null, 0.0, truncate(result.stdout(), 100_000));
        } catch (IOException e) {
            throw new ProviderException(Kind.UNAVAILABLE, "Could not run " + toolName() + ": " + e.getMessage(), e);
        } finally {
            deleteQuietly(dir);
        }
    }

    List<String> command(Path scanDir, String containerPath) {
        return List.of(settings.dockerBinary(), "run", "--rm",
                "--network", "none",
                "--read-only",
                "--cap-drop", "ALL",
                "--security-opt", "no-new-privileges",
                "--pids-limit", "128",
                "--memory", settings.memory(),
                "--cpus", settings.cpus(),
                "--user", "65534:65534",
                "--tmpfs", "/tmp:rw,size=64m",
                "-e", "HOME=/tmp",
                "-v", scanDir.toAbsolutePath() + ":/src:ro",
                settings.image(),
                containerPath);
    }

    private static String notAnalyzedReason(String stdout) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("reason=\"([a-z_]{1,40})\"").matcher(stdout);
        return m.find() ? m.group(1) : "unspecified";
    }

    /** Loads {@code RULE=CATEGORY,SEVERITY} rows from a classpath resource, failing fast on any malformed row. */
    protected static Properties loadMapping(String resource) {
        Properties p = new Properties();
        try (InputStream in = SandboxedJavaTool.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing mapping resource " + resource);
            }
            p.load(in);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read mapping " + resource, e);
        }
        for (String key : p.stringPropertyNames()) {
            parseMapped(p.getProperty(key).trim(), resource + ": " + key);
        }
        return p;
    }

    protected static Mapped lookup(Properties mapping, String rule, Severity fallbackSeverity) {
        String v = mapping.getProperty(rule);
        return v == null ? new Mapped(BugCategory.OTHER, fallbackSeverity) : parseMapped(v.trim(), rule);
    }

    private static Mapped parseMapped(String value, String what) {
        String[] parts = value.split(",");
        if (parts.length != 2) {
            throw new IllegalStateException("Bad mapping row for " + what + ": " + value);
        }
        try {
            BugCategory cat = BugCategory.valueOf(parts[0].trim());
            return new Mapped(cat, Severity.valueOf(parts[1].trim()));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Bad category or severity for " + what + ": " + value);
        }
    }

    /** Output is untrusted: strip control characters and cap the length. */
    protected static String clean(String s) {
        return truncate(s == null ? "" : s.replaceAll("\\p{Cntrl}", " ").trim(), MAX_TEXT);
    }

    protected static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            log.debug("Could not clean scan dir {}", dir);
        }
    }
}
