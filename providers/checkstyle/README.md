# Checkstyle sandbox image

`reviewbench/checkstyle:1` runs Checkstyle **14.5.0** (pinned in `pom.xml`) on one Java source file.

**Be realistic about what this finds.** Checkstyle is a syntax-level style and hygiene tool: no types, no data flow,
no knowledge of what the code is for. `checkstyle.xml` is a curated, bug-oriented subset (empty catch blocks, catching
`Exception`, `equals` without `hashCode`, `==` on string literals, missing `default`, fall-through, inner assignment,
and similar), chosen for general bug-proneness and **not** tuned to the dataset. Naming, Javadoc, whitespace, import
and design checks are deliberately excluded. Expect it to find few genuine defects; its measured result on the
dataset is at the bottom.

## Build

```bash
docker build -t reviewbench/checkstyle:1 providers/checkstyle   # needs network once (Maven Central + base images)
```

## Run (the sandbox the backend uses)

```bash
docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
  --pids-limit 128 --memory 512m --cpus 1 --user 65534:65534 --tmpfs /tmp:rw,size=64m -e HOME=/tmp \
  -v <scan dir>:/src:ro reviewbench/checkstyle:1 /src/<relative/path/File.java>
```

* The single argument must start with `/src/`, contain no `..`, and exist. Otherwise: exit 64 (usage) or 66 (missing).
* **stdout**: Checkstyle XML only (`<checkstyle><file name="..."><error line= column= severity= message= source=/></file></checkstyle>`).
  `source` is the check's fully qualified class; look it up in `mapping.properties`.
* **stderr**: diagnostics only.
* **exit 0**: the tool ran (with or without findings). **Non-zero**: the tool failed (for example a file it cannot
  parse); do not score that as a clean result.
* The `file name` attribute is the path as given, i.e. `/src/<relative path>`; strip the `/src/` prefix to get the
  case's `filePath`.
* All violations are `severity="warning"` in the XML. Use `mapping.properties` for the ReviewBench severity.

## `mapping.properties`

`<fully qualified check class>=CATEGORY,SEVERITY`, `#` comments. 24 checks, all verified to exist in the 14.5.0 jar.
Unlisted sources should map to `OTHER,LOW`. Several checks map to `OTHER` because no honest ReviewBench category
applies.

## Samples (real output)

`samples/with-findings.xml` (one `IllegalCatch` violation, from dataset case RB-0007 modified code) and
`samples/no-findings.xml` (RB-0028 modified code). Produced by running the image as above.

## Measured on the Java dataset cases (18 files: 13 buggy, 5 clean; modified and original versions)

| | modified | original (pre-change) |
|---|---|---|
| findings on buggy cases | 1 | 0 |
| findings on clean cases | 0 | 0 |
| tool failures | 0 | 0 |

The single finding (`IllegalCatchCheck`, RB-0007 line 22) is on the expected defect's line range. So Checkstyle found
at most 1 of the 13 buggy Java cases. Runtime is about 3 s per file, almost all of it JVM and container start-up.
The config was not tuned after seeing these results.
