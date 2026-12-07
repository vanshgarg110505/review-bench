package com.reviewbench.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.error.ProviderException.Kind;
import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.common.model.Severity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Parser tests use REAL tool output captured from the sandbox images (src/test/resources/provider-samples). */
class JavaToolProvidersTest {

    @TempDir
    Path tmp;

    private static final CodeChange CHANGE = new CodeChange("C1", "java", "src/main/java/com/acme/Foo.java", "old",
            "class Foo {}", "diff");

    private static String sample(String name) throws IOException {
        return new String(JavaToolProvidersTest.class.getResourceAsStream("/provider-samples/" + name).readAllBytes(),
                StandardCharsets.UTF_8);
    }

    private SandboxedJavaTool.Settings settings() {
        return new SandboxedJavaTool.Settings("docker", "reviewbench/test:1", tmp, Duration.ofSeconds(5), "256m", "1");
    }

    private CheckstyleProvider checkstyle(ProcessRunner r) {
        return new CheckstyleProvider(settings(), r);
    }

    private SpotBugsProvider spotbugs(ProcessRunner r) {
        return new SpotBugsProvider(settings(), r);
    }

    private static ProcessRunner returning(int exit, String out, String err) {
        return (cmd, t) -> new ProcessRunner.Result(exit, out, err, false);
    }

    // ---- Checkstyle -------------------------------------------------------------------------------------------

    @Test
    void checkstyleRealOutputBecomesAMappedFindingAtThePathWeGave() throws Exception {
        ReviewResult r = checkstyle(returning(0, sample("checkstyle-with-findings.xml"), "")).review(CHANGE);
        assertThat(r.findings()).hasSize(1);
        Finding f = r.findings().get(0);
        assertThat(f.filePath()).as("tool path /src/... must not leak into findings").isEqualTo(CHANGE.filePath());
        assertThat(f.lineStart()).isEqualTo(22);
        assertThat(f.lineEnd()).isEqualTo(22);
        assertThat(f.category()).isEqualTo(BugCategory.EXCEPTION_HANDLING);
        assertThat(f.severity()).isEqualTo(Severity.MEDIUM);
        assertThat(f.message()).contains("Catching 'Exception' is not allowed.");
        assertThat(f.rootCause()).isEqualTo("Checkstyle rule IllegalCatch");
    }

    @Test
    void checkstyleCleanFileIsAnEmptyOkResult() throws Exception {
        assertThat(checkstyle(returning(0, sample("checkstyle-no-findings.xml"), "")).review(CHANGE).findings()).isEmpty();
    }

    @Test
    void unmappedCheckstyleRulesBecomeOtherLow() {
        String xml = "<checkstyle><file name=\"/src/x\"><error line=\"3\" severity=\"warning\" message=\"m\" source=\"com.example.NewCheck\"/></file></checkstyle>";
        Finding f = checkstyle(returning(0, xml, "")).review(CHANGE).findings().get(0);
        assertThat(f.category()).isEqualTo(BugCategory.OTHER);
        assertThat(f.severity()).isEqualTo(Severity.LOW);
    }

    @Test
    void checkstyleMalformedOutputIsMalformed() {
        for (String bad : new String[] {"", "not xml", "<other/>", "<checkstyle><file><error line=\"x\" source=\"a\"/></file></checkstyle>",
                "<checkstyle><file><error line=\"0\" source=\"a\"/></file></checkstyle>"}) {
            assertThatThrownBy(() -> checkstyle(returning(0, bad, "")).review(CHANGE)).as(bad)
                    .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED));
        }
    }

    // ---- SpotBugs ---------------------------------------------------------------------------------------------

    @Test
    void spotbugsRealOutputIsMappedWithLocationFromTheBugsOwnSourceLine() throws Exception {
        ReviewResult r = spotbugs(returning(0, sample("spotbugs-with-findings.xml"), "")).review(CHANGE);
        assertThat(r.findings()).hasSize(3);

        Finding sql = r.findings().stream().filter(f -> f.rootCause().endsWith("SQL_INJECTION_JDBC")).findFirst().orElseThrow();
        assertThat(sql.filePath()).as("sourcepath in the XML is package-relative and must not be used").isEqualTo(CHANGE.filePath());
        assertThat(sql.category()).isEqualTo(BugCategory.SQL_INJECTION);
        assertThat(sql.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(sql.lineStart()).as("bug's own SourceLine, not the whole method range 19-31").isEqualTo(23);
        assertThat(sql.lineEnd()).isEqualTo(23);

        Finding expose = r.findings().stream().filter(f -> f.rootCause().endsWith("EI_EXPOSE_REP2")).findFirst().orElseThrow();
        assertThat(expose.category()).isEqualTo(BugCategory.OTHER);
        assertThat(expose.lineStart()).isEqualTo(15);
    }

    @Test
    void spotbugsAnalyzedCleanFileIsOkWithNoFindings() throws Exception {
        assertThat(spotbugs(returning(0, sample("spotbugs-no-findings.xml"), "")).review(CHANGE).findings()).isEmpty();
    }

    @Test
    void spotbugsNotAnalyzedIsAFailureNeverACleanPass() throws Exception {
        String marker = sample("spotbugs-not-analyzed.xml");
        assertThatThrownBy(() -> spotbugs(returning(3, marker, "javac error")).review(CHANGE))
                .isInstanceOfSatisfying(ProviderException.class, e -> {
                    assertThat(e.kind()).isEqualTo(Kind.NOT_ANALYZED);
                    assertThat(e.getMessage()).contains("compile_failed");
                });
        // Even a zero exit with the marker on stdout must not become an empty OK result.
        assertThatThrownBy(() -> spotbugs(returning(0, marker, "")).review(CHANGE))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.NOT_ANALYZED));
    }

    @Test
    void unknownSpotbugsPatternsFallBackToOtherWithPrioritySeverity() {
        String xml = "<BugCollection><BugInstance type=\"BRAND_NEW_PATTERN\" priority=\"1\"><LongMessage>m</LongMessage>"
                + "<SourceLine start=\"5\" end=\"6\"/></BugInstance></BugCollection>";
        Finding f = spotbugs(returning(0, xml, "")).review(CHANGE).findings().get(0);
        assertThat(f.category()).isEqualTo(BugCategory.OTHER);
        assertThat(f.severity()).isEqualTo(Severity.HIGH);
        assertThat(f.lineStart()).isEqualTo(5);
        assertThat(f.lineEnd()).isEqualTo(6);
    }

    @Test
    void spotbugsMalformedOutputIsMalformed() {
        for (String bad : new String[] {"", "garbage", "<Other/>", "<BugCollection><BugInstance priority=\"1\"/></BugCollection>"}) {
            assertThatThrownBy(() -> spotbugs(returning(0, bad, "")).review(CHANGE)).as(bad)
                    .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED));
        }
    }

    // ---- shared sandbox behaviour -----------------------------------------------------------------------------

    @Test
    void xmlWithDoctypeOrEntitiesIsRejectedNotExpanded() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><checkstyle>&e;</checkstyle>";
        assertThatThrownBy(() -> checkstyle(returning(0, xxe, "")).review(CHANGE))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED));
        String bomb = "<?xml version=\"1.0\"?><!DOCTYPE l [<!ENTITY a \"aaaa\"><!ENTITY b \"&a;&a;&a;&a;\">]><BugCollection>&b;</BugCollection>";
        assertThatThrownBy(() -> spotbugs(returning(0, bomb, "")).review(CHANGE))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED));
    }

    @Test
    void dockerCommandIsSandboxedMountsReadOnlyAndPassesTheContainerPath() {
        List<List<String>> seen = new ArrayList<>();
        checkstyle((cmd, t) -> {
            seen.add(cmd);
            return new ProcessRunner.Result(0, "<checkstyle/>", "", false);
        }).review(CHANGE);
        List<String> cmd = seen.get(0);
        assertThat(cmd).containsSubsequence("--network", "none");
        assertThat(cmd).contains("--read-only", "--cap-drop", "ALL", "no-new-privileges");
        assertThat(cmd).containsSubsequence("--user", "65534:65534");
        assertThat(cmd).doesNotContain("--privileged", "sh", "-c", "bash");
        assertThat(cmd.stream().filter(s -> s.endsWith(":/src:ro"))).hasSize(1);
        assertThat(cmd.get(cmd.size() - 1)).isEqualTo("/src/src/main/java/com/acme/Foo.java");
    }

    @Test
    void pathTraversalAndNonJavaFilesAreRejectedBeforeAnyContainerRuns() {
        List<List<String>> seen = new ArrayList<>();
        ProcessRunner spy = (cmd, t) -> {
            seen.add(cmd);
            return new ProcessRunner.Result(0, "<checkstyle/>", "", false);
        };
        for (String evil : List.of("../../etc/passwd.java", "/etc/passwd.java", "a/../../b.java", "src/Foo.py", "src/Foo")) {
            assertThatThrownBy(() -> checkstyle(spy).review(new CodeChange("X", "java", evil, "", "x", "")))
                    .as(evil).isInstanceOf(ProviderException.class);
        }
        assertThat(seen).isEmpty();
    }

    @Test
    void timeoutNonZeroExitAndMissingDockerAreClassifiedAndScratchDirIsRemoved() throws IOException {
        assertThatThrownBy(() -> checkstyle((c, t) -> new ProcessRunner.Result(-1, "", "timed out", true)).review(CHANGE))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.ERROR));
        assertThatThrownBy(() -> spotbugs(returning(1, "", "boom")).review(CHANGE))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.ERROR));
        assertThatThrownBy(() -> spotbugs(returning(125, "", "Unable to find image 'x' locally")).review(CHANGE))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNAVAILABLE));
        assertThatThrownBy(() -> checkstyle((c, t) -> {
            throw new IOException("Cannot run program \"docker\"");
        }).review(CHANGE)).isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNAVAILABLE));
        try (var s = Files.list(tmp)) {
            assertThat(s).as("scan directories are cleaned up").isEmpty();
        }
    }

    @Test
    void capabilitiesAreJavaOnlyNotSyntheticAndNeedDocker() {
        for (CodeReviewProvider p : List.of(checkstyle(returning(0, "", "")), spotbugs(returning(0, "", "")))) {
            var caps = p.getCapabilities();
            assertThat(caps.languages()).containsExactly("java");
            assertThat(caps.synthetic()).isFalse();
            assertThat(caps.requiresDocker()).isTrue();
            assertThat(caps.requiresNetwork()).isFalse();
        }
    }

    @Test
    void bundledMappingFilesAreWellFormed() {
        // loadMapping runs in the providers' static initializers; any bad row would already have failed class loading.
        assertThat(checkstyle(returning(0, "", "")).getProviderName()).isEqualTo("local-checkstyle");
        assertThat(spotbugs(returning(0, "", "")).getProviderName()).isEqualTo("local-spotbugs");
    }
}
