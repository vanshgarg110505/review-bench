package com.reviewbench.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.common.model.Severity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalStaticAnalysisProviderTest {

    @TempDir
    Path tmp;

    private static final String SEMGREP_JSON = """
            {"results":[{"check_id":"rb.sql-concat","start":{"line":12},"end":{"line":13},
              "extra":{"message":"SQL built by concatenation\\u0007","severity":"ERROR",
                       "metadata":{"reviewbench_category":"sql_injection","reviewbench_severity":"critical"}}}]}
            """;

    private static final CodeChange CHANGE = new CodeChange("C1", "java", "src/UserDao.java", "old", "new code", "diff");

    private LocalStaticAnalysisProvider provider(ProcessRunner runner) {
        var settings = new LocalStaticAnalysisProvider.Settings("docker", "reviewbench/semgrep:test", tmp.resolve("rules"),
                tmp.resolve("ws"), Duration.ofSeconds(5), "256m", "1");
        return new LocalStaticAnalysisProvider(settings, runner);
    }

    @Test
    void parsesFindingsAndNormalizesCategoryAndSeverity() {
        List<List<String>> commands = new ArrayList<>();
        ProcessRunner runner = (cmd, timeout) -> {
            commands.add(cmd);
            return new ProcessRunner.Result(0, SEMGREP_JSON, "", false);
        };
        ReviewResult result = provider(runner).review(CHANGE);

        assertThat(result.findings()).hasSize(1);
        var f = result.findings().get(0);
        assertThat(f.filePath()).isEqualTo("src/UserDao.java");
        assertThat(f.lineStart()).isEqualTo(12);
        assertThat(f.lineEnd()).isEqualTo(13);
        assertThat(f.category()).isEqualTo(BugCategory.SQL_INJECTION);
        assertThat(f.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(f.message()).doesNotContain("\u0007");
    }

    @Test
    void dockerCommandIsSandboxedAndNeverUsesAShell() {
        List<List<String>> commands = new ArrayList<>();
        provider((cmd, t) -> {
            commands.add(cmd);
            return new ProcessRunner.Result(0, "{\"results\":[]}", "", false);
        }).review(CHANGE);

        List<String> cmd = commands.get(0);
        assertThat(cmd).containsSubsequence("--network", "none");
        assertThat(cmd).contains("--read-only", "--cap-drop", "ALL", "--pids-limit", "no-new-privileges");
        assertThat(cmd).containsSubsequence("--user", "65534:65534");
        assertThat(cmd).doesNotContain("--privileged", "sh", "-c", "bash");
        assertThat(cmd.stream().filter(s -> s.endsWith(":/src:ro"))).hasSize(1);
    }

    @Test
    void scanDirectoryIsRemovedAfterwards() throws IOException {
        provider((cmd, t) -> new ProcessRunner.Result(0, "{\"results\":[]}", "", false)).review(CHANGE);
        try (var s = Files.list(tmp.resolve("ws"))) {
            assertThat(s).isEmpty();
        }
    }

    @Test
    void timeoutBecomesProviderError() {
        var p = provider((cmd, t) -> new ProcessRunner.Result(-1, "", "timed out", true));
        assertThatThrownBy(() -> p.review(CHANGE)).isInstanceOf(ProviderException.class)
                .hasMessageContaining("timed out");
    }

    @Test
    void nonZeroExitIsAnError() {
        var p = provider((cmd, t) -> new ProcessRunner.Result(2, "", "boom", false));
        assertThatThrownBy(() -> p.review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(ProviderException.Kind.ERROR));
    }

    @Test
    void missingDockerIsUnavailable() {
        var p = provider((cmd, t) -> {
            throw new IOException("Cannot run program \"docker\"");
        });
        assertThatThrownBy(() -> p.review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(ProviderException.Kind.UNAVAILABLE));
    }

    @Test
    void malformedJsonIsMalformed() {
        var p = provider((cmd, t) -> new ProcessRunner.Result(0, "not json", "", false));
        assertThatThrownBy(() -> p.review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(ProviderException.Kind.MALFORMED));
        var p2 = provider((cmd, t) -> new ProcessRunner.Result(0, "{\"errors\":[]}", "", false));
        assertThatThrownBy(() -> p2.review(CHANGE)).isInstanceOf(ProviderException.class);
    }

    @Test
    void pathTraversalInCaseFilePathIsRejected() {
        var p = provider((cmd, t) -> new ProcessRunner.Result(0, "{\"results\":[]}", "", false));
        for (String evil : List.of("../../etc/passwd", "a/../../b.java", "/etc/passwd")) {
            var change = new CodeChange("X", "java", evil, "", "x", "");
            assertThatThrownBy(() -> p.review(change)).isInstanceOf(ProviderException.class);
        }
    }

    @Test
    void hugeOrControlCharacterOutputIsSanitized() {
        String msg = "x".repeat(5000) + "\\u001b[31m";
        String json = "{\"results\":[{\"check_id\":\"r\",\"start\":{\"line\":1},\"end\":{\"line\":1},"
                + "\"extra\":{\"message\":\"" + msg + "\",\"severity\":\"WARNING\",\"metadata\":{}}}]}";
        var findings = SemgrepOutputParser.parse(json, "a.java");
        assertThat(findings.get(0).message()).hasSizeLessThanOrEqualTo(1000).doesNotContain("\u001b");
        assertThat(findings.get(0).category()).isEqualTo(BugCategory.OTHER);
        assertThat(findings.get(0).severity()).isEqualTo(Severity.MEDIUM);
    }
}
