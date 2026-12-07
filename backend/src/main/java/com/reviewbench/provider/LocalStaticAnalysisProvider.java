package com.reviewbench.provider;

import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.ProviderCapabilities;
import com.reviewbench.common.model.ReviewResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs Semgrep (community rules supplied locally) against the modified file inside a throwaway Docker
 * container: no network, non-root, read-only root filesystem, all capabilities dropped, memory/CPU/pid
 * limits, hard timeout. Submitted code is only ever read by the scanner, never executed.
 */
public class LocalStaticAnalysisProvider implements CodeReviewProvider {

    private static final Logger log = LoggerFactory.getLogger(LocalStaticAnalysisProvider.class);

    public record Settings(String dockerBinary, String image, Path rulesDir, Path workspaceRoot,
                           Duration timeout, String memory, String cpus) {}

    private final Settings settings;
    private final ProcessRunner runner;

    public LocalStaticAnalysisProvider(Settings settings, ProcessRunner runner) {
        this.settings = settings;
        this.runner = runner;
    }

    @Override
    public String getProviderName() {
        return "local-semgrep";
    }

    @Override
    public ProviderCapabilities getCapabilities() {
        return new ProviderCapabilities(Set.of("java", "python", "javascript", "typescript", "go"),
                false, false, true, "semgrep-docker:" + settings.image());
    }

    @Override
    public ReviewResult review(CodeChange change) {
        Path dir = null;
        try {
            Files.createDirectories(settings.workspaceRoot());
            dir = Files.createTempDirectory(settings.workspaceRoot(), "scan-");
            Path file = resolveInside(dir, change.filePath());
            Files.createDirectories(file.getParent());
            Files.writeString(file, change.modifiedCode(), StandardCharsets.UTF_8);

            ProcessRunner.Result result = runner.run(dockerCommand(dir), settings.timeout());
            if (result.timedOut()) {
                throw new ProviderException(ProviderException.Kind.ERROR, "Static analysis timed out");
            }
            // Semgrep exits 0 (no findings) or 1 (findings) with --error unset; anything else is a failure.
            if (result.exitCode() != 0) {
                log.warn("semgrep container exited {}: {}", result.exitCode(), truncate(result.stderr()));
                throw new ProviderException(
                        result.stderr().contains("Cannot connect") || result.stderr().contains("Unable to find image")
                                ? ProviderException.Kind.UNAVAILABLE : ProviderException.Kind.ERROR,
                        "Static analysis failed with exit code " + result.exitCode() + ": " + truncate(result.stderr()));
            }
            List<Finding> findings = new ArrayList<>(SemgrepOutputParser.parse(result.stdout(), change.filePath()));
            return new ReviewResult(findings, null, null, 0.0, truncate(result.stdout()));
        } catch (IOException e) {
            throw new ProviderException(ProviderException.Kind.UNAVAILABLE, "Could not run static analysis: " + e.getMessage(), e);
        } finally {
            deleteQuietly(dir);
        }
    }

    List<String> dockerCommand(Path scanDir) {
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
                "-v", settings.rulesDir().toAbsolutePath() + ":/rules:ro",
                settings.image(),
                "semgrep", "scan", "--config", "/rules", "--json", "--quiet", "--metrics", "off",
                "--disable-version-check", "/src");
    }

    /** Rejects any case file path that would escape the scan directory. */
    static Path resolveInside(Path base, String relative) {
        Path resolved = base.resolve(relative).normalize();
        if (!resolved.startsWith(base.normalize()) || resolved.equals(base.normalize())) {
            throw new ProviderException(ProviderException.Kind.ERROR, "Unsafe file path: " + relative);
        }
        return resolved;
    }

    private static String truncate(String s) {
        return s.length() > 2000 ? s.substring(0, 2000) : s;
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            log.debug("Could not clean scan dir {}", dir);
        }
    }
}
