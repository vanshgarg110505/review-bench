package com.reviewbench.dataset;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.Severity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Loads a dataset directory:
 * <pre>
 * dataset.yaml
 * cases/{ID}/case.yaml, original/{file}, modified/{file}, change.diff
 * </pre>
 * Files are only read from beneath the dataset root; case ids and file names are validated so
 * a malicious case cannot traverse outside it.
 */
public class DatasetLoader {

    private static final java.util.regex.Pattern SAFE_ID = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final ObjectMapper yaml = new ObjectMapper(new YAMLFactory())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);

    public record DatasetMeta(String name, String version, String description) {}

    public record LoadedDataset(DatasetMeta meta, String contentHash, List<BenchmarkCaseDefinition> cases) {}

    record RawExpected(int lineStart, Integer lineEnd, String category, String severity, String message,
                       String rootCause, String remediation) {}

    record RawCase(String id, String language, String category, String severity, boolean clean,
                   String description, String filePath, String explanation, String remediation,
                   List<RawExpected> expectedFindings, String verifiedBy, String verifiedAt) {}

    public LoadedDataset load(Path root) throws IOException {
        Path realRoot = root.toRealPath();
        DatasetMeta meta = yaml.readValue(realRoot.resolve("dataset.yaml").toFile(), DatasetMeta.class);
        Path casesDir = realRoot.resolve("cases");
        List<BenchmarkCaseDefinition> cases = new ArrayList<>();
        MessageDigest digest = sha256();

        List<Path> caseDirs;
        try (Stream<Path> s = Files.list(casesDir)) {
            caseDirs = s.filter(Files::isDirectory).sorted(Comparator.comparing(p -> p.getFileName().toString())).toList();
        }
        for (Path dir : caseDirs) {
            cases.add(loadCase(realRoot, dir, digest));
        }
        return new LoadedDataset(meta, HexFormat.of().formatHex(digest.digest()), List.copyOf(cases));
    }

    private BenchmarkCaseDefinition loadCase(Path root, Path dir, MessageDigest digest) throws IOException {
        Path caseFile = dir.resolve("case.yaml");
        byte[] caseBytes = Files.readAllBytes(caseFile);
        RawCase raw = yaml.readValue(caseBytes, RawCase.class);
        digest.update(lineEndingNeutral(caseBytes));

        if (raw.id() == null || !SAFE_ID.matcher(raw.id()).matches() || !raw.id().equals(dir.getFileName().toString())) {
            throw new DatasetException("Case id must match its directory name and be [A-Za-z0-9_-]: " + dir.getFileName());
        }
        String relative = requireSafeRelative(raw.filePath(), raw.id());
        String baseName = Path.of(relative).getFileName().toString();

        String original = readInside(root, dir.resolve("original").resolve(baseName), digest);
        String modified = readInside(root, dir.resolve("modified").resolve(baseName), digest);
        String diff = readInside(root, dir.resolve("change.diff"), digest);

        List<BenchmarkCaseDefinition.ExpectedFinding> expected = new ArrayList<>();
        for (RawExpected e : raw.expectedFindings() == null ? List.<RawExpected>of() : raw.expectedFindings()) {
            expected.add(new BenchmarkCaseDefinition.ExpectedFinding(
                    e.lineStart(), e.lineEnd() == null ? e.lineStart() : e.lineEnd(),
                    parseCategory(e.category(), raw.id()), parseSeverity(e.severity(), raw.id()),
                    e.message(), e.rootCause(), e.remediation()));
        }
        return new BenchmarkCaseDefinition(raw.id(), raw.language(), parseCategory(raw.category(), raw.id()),
                parseSeverity(raw.severity(), raw.id()), raw.clean(), raw.description(), relative,
                original, modified, diff, raw.explanation(), raw.remediation(), List.copyOf(expected),
                raw.verifiedBy(), raw.verifiedAt());
    }

    private static BugCategory parseCategory(String value, String id) {
        BugCategory c = BugCategory.parseOrOther(value);
        if (c == BugCategory.OTHER && !"OTHER".equalsIgnoreCase(value)) {
            throw new DatasetException("Unknown category '" + value + "' in case " + id);
        }
        return c;
    }

    private static Severity parseSeverity(String value, String id) {
        try {
            return Severity.valueOf(value.trim().toUpperCase());
        } catch (RuntimeException ex) {
            throw new DatasetException("Unknown severity '" + value + "' in case " + id);
        }
    }

    private static String requireSafeRelative(String path, String id) {
        if (path == null || path.isBlank() || path.startsWith("/") || path.contains("\\") || path.contains("..")
                || path.matches("^[A-Za-z]:.*")) {
            throw new DatasetException("Unsafe or missing filePath in case " + id + ": " + path);
        }
        return path;
    }

    private static String readInside(Path root, Path file, MessageDigest digest) throws IOException {
        Path real = file.toRealPath();
        if (!real.startsWith(root)) {
            throw new DatasetException("Path escapes dataset root: " + file);
        }
        byte[] bytes = Files.readAllBytes(real);
        digest.update(lineEndingNeutral(bytes));
        return new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static final String CRLF = String.valueOf((char) 13) + (char) 10;
    private static final String LF = String.valueOf((char) 10);

    /** The content hash must not depend on how a checkout stored line endings (Windows autocrlf vs Linux). */
    static byte[] lineEndingNeutral(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8).replace(CRLF, LF).getBytes(StandardCharsets.UTF_8);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
