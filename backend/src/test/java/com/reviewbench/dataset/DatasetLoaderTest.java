package com.reviewbench.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.reviewbench.common.model.BugCategory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatasetLoaderTest {

    private static final Path REAL_DATASET = Path.of("..", "dataset");
    private static final String CRLF = String.valueOf((char) 13) + (char) 10;
    private static final String LF = String.valueOf((char) 10);

    private final DatasetLoader loader = new DatasetLoader();

    @Test
    void shippedDatasetLoadsAndIsInternallyConsistent() throws IOException {
        var ds = loader.load(REAL_DATASET);

        assertThat(ds.cases().size()).isGreaterThanOrEqualTo(30);
        assertThat(ds.contentHash()).hasSize(64);
        assertThat(ds.cases()).extracting(BenchmarkCaseDefinition::id).doesNotHaveDuplicates();

        long clean = ds.cases().stream().filter(BenchmarkCaseDefinition::clean).count();
        assertThat(clean).isGreaterThanOrEqualTo(8);

        Set<BugCategory> covered = ds.cases().stream().filter(c -> !c.clean())
                .map(BenchmarkCaseDefinition::category).collect(Collectors.toSet());
        assertThat(covered).containsAll(Arrays.stream(BugCategory.values())
                .filter(c -> c != BugCategory.OTHER).toList());

        for (BenchmarkCaseDefinition c : ds.cases()) {
            int lines = c.modifiedCode().split("\n", -1).length;
            if (c.clean()) {
                assertThat(c.expectedFindings()).as(c.id()).isEmpty();
            } else {
                assertThat(c.expectedFindings()).as(c.id()).isNotEmpty();
            }
            for (var e : c.expectedFindings()) {
                assertThat(e.lineStart()).as(c.id()).isBetween(1, lines);
                assertThat(e.lineEnd()).as(c.id()).isBetween(e.lineStart(), lines);
            }
            assertThat(c.gitDiff()).as(c.id()).isNotBlank();
            assertThat(c.originalCode()).as(c.id()).isNotEqualTo(c.modifiedCode());
        }
    }

    @Test
    void providerFacingChangeNeverContainsGroundTruth() throws IOException {
        var ds = loader.load(REAL_DATASET);
        for (BenchmarkCaseDefinition c : ds.cases()) {
            String exposed = c.toCodeChange().toString();
            assertThat(exposed).as(c.id()).doesNotContain(c.explanation()).doesNotContain(c.remediation());
            assertThat(c.toCodeChange().getClass().getRecordComponents())
                    .extracting(rc -> rc.getName())
                    .doesNotContain("category", "severity", "expectedFindings", "explanation", "remediation");
        }
    }

    @Test
    void contentHashIsStableAcrossLoads() throws IOException {
        assertThat(loader.load(REAL_DATASET).contentHash()).isEqualTo(loader.load(REAL_DATASET).contentHash());
    }

    @Test
    void contentHashIsIdenticalForLfAndCrlfCheckouts(@TempDir Path tmp) throws IOException {
        Path crlf = tmp.resolve("crlf");
        try (var walk = Files.walk(REAL_DATASET)) {
            for (Path src : walk.filter(Files::isRegularFile).filter(p -> !p.toString().contains("tools")).toList()) {
                Path dst = crlf.resolve(REAL_DATASET.relativize(src).toString());
                Files.createDirectories(dst.getParent());
                Files.writeString(dst, Files.readString(src).replace(CRLF, LF).replace(LF, CRLF));
            }
        }
        assertThat(Files.readString(crlf.resolve("cases/RB-0001/case.yaml"))).contains(CRLF);
        var lf = loader.load(REAL_DATASET);
        var windows = loader.load(crlf);
        assertThat(windows.contentHash()).as("CRLF checkout must hash the same as LF").isEqualTo(lf.contentHash());
        assertThat(windows.cases().get(0).modifiedCode()).doesNotContain(String.valueOf((char) 13));
        assertThat(windows.cases()).hasSameSizeAs(lf.cases());
    }

    @Test
    void rejectsPathTraversalInFilePath(@TempDir Path tmp) throws IOException {
        Path root = skeleton(tmp, "RB-1", "../../etc/passwd");
        assertThatThrownBy(() -> loader.load(root)).isInstanceOf(DatasetException.class).hasMessageContaining("Unsafe");
    }

    @Test
    void rejectsCaseIdNotMatchingDirectory(@TempDir Path tmp) throws IOException {
        Path root = skeleton(tmp, "RB-1", "A.java");
        Files.move(root.resolve("cases/RB-1"), root.resolve("cases/RB-2"));
        assertThatThrownBy(() -> loader.load(root)).isInstanceOf(DatasetException.class).hasMessageContaining("match");
    }

    @Test
    void rejectsUnknownCategoryAndUnknownFields(@TempDir Path tmp) throws IOException {
        Path root = skeleton(tmp, "RB-1", "A.java");
        Path yaml = root.resolve("cases/RB-1/case.yaml");
        Files.writeString(yaml, Files.readString(yaml).replace("SQL_INJECTION", "NOT_A_CATEGORY"));
        assertThatThrownBy(() -> loader.load(root)).isInstanceOf(DatasetException.class);

        Files.writeString(yaml, Files.readString(yaml).replace("NOT_A_CATEGORY", "SQL_INJECTION") + "surprise: true\n");
        assertThatThrownBy(() -> loader.load(root)).isInstanceOf(IOException.class);
    }

    @Test
    void rejectsSymlinkEscapingDatasetRoot(@TempDir Path tmp) throws IOException {
        Path root = skeleton(tmp, "RB-1", "A.java");
        Path secret = Files.writeString(tmp.resolve("secret.txt"), "top secret");
        Path modified = root.resolve("cases/RB-1/modified/A.java");
        Files.delete(modified);
        try {
            Files.createSymbolicLink(modified, secret);
        } catch (UnsupportedOperationException | IOException | SecurityException e) {
            org.junit.jupiter.api.Assumptions.abort("Symlinks not permitted on this system: " + e);
        }
        assertThatThrownBy(() -> loader.load(root)).isInstanceOf(DatasetException.class).hasMessageContaining("escapes");
    }

    private static Path skeleton(Path tmp, String id, String filePath) throws IOException {
        Path root = tmp.resolve("ds");
        Path dir = root.resolve("cases").resolve(id);
        Files.createDirectories(dir.resolve("original"));
        Files.createDirectories(dir.resolve("modified"));
        Files.writeString(root.resolve("dataset.yaml"), "name: t\nversion: 1.0.0\ndescription: d\n");
        List<String> yaml = List.of(
                "id: " + id, "language: java", "category: SQL_INJECTION", "severity: HIGH", "clean: false",
                "description: d", "filePath: " + filePath, "explanation: e", "remediation: r",
                "expectedFindings:", "  - lineStart: 1", "    category: SQL_INJECTION", "    severity: HIGH",
                "    message: m", "verifiedBy: x", "verifiedAt: y");
        Files.write(dir.resolve("case.yaml"), yaml);
        Files.writeString(dir.resolve("original/A.java"), "old");
        Files.writeString(dir.resolve("modified/A.java"), "new");
        Files.writeString(dir.resolve("change.diff"), "diff");
        return root;
    }
}
