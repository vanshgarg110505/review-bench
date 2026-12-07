# SpotBugs sandbox image

`reviewbench/spotbugs:1` runs SpotBugs **4.10.5** with the **FindSecBugs 1.14.0** plugin (security patterns; SpotBugs
core has very few) on one Java source file. Versions are pinned in `pom.xml`. ECJ 3.46.100 is also in the image (see
"Why plain javac").

## The central problem: SpotBugs analyzes bytecode

Dataset cases are single source files that import classes we do not have (Spring, JPA, `com.acme.*`). The entrypoint
compiles the file with **plain `javac` and an empty classpath**, then runs SpotBugs on the result.

I measured both options on the 18 Java cases (modified code):

| approach | compiled | notes |
|---|---|---|
| plain `javac`, no classpath | **10 of 18** | the other 8 reference types that are not available |
| Eclipse ECJ `-proceedOnError` | 18 of 18 produced class files | but every method touching an unresolved type is replaced by `throw new Error("Unresolved compilation problem ...")` (checked with `javap`), so SpotBugs would analyze hollow bytecode and report a false "clean" |

**Decision: javac only.** Reporting "no findings" for code the tool never really saw would silently inflate a
provider's score. When the file does not compile, the entrypoint says so explicitly.

## Build / run

```bash
docker build -t reviewbench/spotbugs:1 providers/spotbugs   # needs network once

docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
  --pids-limit 128 --memory 512m --cpus 1 --user 65534:65534 --tmpfs /tmp:rw,size=64m -e HOME=/tmp \
  -v <scan dir>:/src:ro reviewbench/spotbugs:1 /src/<relative/path/File.java>
```

## Entrypoint contract

| exit | meaning | stdout |
|---|---|---|
| **0** | analyzed. Zero `<BugInstance>` = the tool really found nothing. | SpotBugs `<BugCollection>` XML (`-xml:withMessages`) |
| **3** | **NOT ANALYZED**: did not compile standalone, or produced no classes. **Must not be scored as a clean pass.** | `<ReviewBenchStatus status="NOT_ANALYZED" reason="compile_failed"/>` (or `reason="no_classes"`) |
| 64 / 66 | usage error / missing input | none |
| other | the tool itself failed | none |

stderr carries diagnostics (javac's first 1500 bytes on failure; SLF4J "no providers" warnings are harmless noise).
Suggested adapter mapping: exit 0 -> OK, exit 3 -> an execution that is recorded but not scored as a pass (e.g.
`SKIPPED`/`UNAVAILABLE` with the reason), anything else -> `ERROR`.

## Output details for the parser

* Each `<BugInstance type= priority= rank= category=>`; look `type` up in `mapping.properties`.
  `priority` 1/2/3 = high/medium/low; `rank` 1 (worst) to 20.
* Line numbers: the first-level `<SourceLine start= end=>` of a `BugInstance` is the best location (the reported line);
  `<Method><SourceLine>` is the whole method range. Use the former for `lineStart/lineEnd`.
* `<LongMessage>` is the human description. `sourcepath` is `com/acme/orders/OrderSearchDao.java` (package-relative),
  **not** the case's `filePath`: the adapter must report the file path it was given, not this one.
* A single input file can produce several classes; findings may come from any.
* Analysis settings: default report threshold (medium and above) and `-effort:max`; inputs are one small file, so the
  extra analysis costs little.

## `mapping.properties`

`<pattern type>=CATEGORY,SEVERITY`, 174 patterns across SpotBugs core and FindSecBugs, every id verified against
the pattern list inside the pinned jars. Unlisted types: `OTHER`, severity from `priority`. Mappings are by what each
pattern family means in general, not from any benchmark case. Many SpotBugs "STYLE" and `EI_EXPOSE_REP*` patterns have
no honest ReviewBench category and map to `OTHER,LOW`.

## Samples (real output)

* `samples/with-findings.xml`: RB-0002 modified (3 findings). Timestamps and temp dir names normalized.
* `samples/no-findings.xml`: RB-0029 modified (analyzed, zero bugs).
* `samples/not-analyzed.xml`: RB-0001 modified (exit 3, marker only).

## Measured on the Java dataset cases (18 files; modified and original)

| | analyzed | NOT analyzed | findings |
|---|---|---|---|
| buggy, modified (13) | 7 | 6 | 3 (all in RB-0002) |
| buggy, original (13) | 7 | 6 | 1 |
| clean, modified (5) | 3 | 2 | 2 (all in RB-0028) |
| clean, original (5) | 3 | 2 | 1 |

* Not analyzed (modified): RB-0001, 0003, 0007, 0008, 0012, 0013 (buggy) and RB-0031, 0032 (clean).
* RB-0002's `SQL_INJECTION_JDBC` and `SQL_PREPARED_STATEMENT_GENERATED_FROM_NONCONSTANT_STRING` (line 23) are 3 lines
  from the expected defect (line 20, same category): 1 plausible true positive among 13 buggy cases. The `EI_EXPOSE_REP2` findings are noise.
* **False positive on a clean case:** RB-0028 `SQL_INJECTION_JDBC` (line 27). The query is
  `"... ORDER BY " + column` where `column` comes from a `switch` over fixed string literals, so it is not injectable;
  FindSecBugs flags the concatenation without proving the value is constant. This is a real limitation of the tool.
* Runtime: about 13 s per analyzed file (max 20 s); about 2 s when it exits 3 early. One run of RB-0028 was recorded
  at 5485 s during the long measurement; a re-run of the same file took 15.9 s. I did not determine the cause of the
  outlier (the elapsed time spanned a long wall-clock gap), so treat the per-file time as about 13 s.
* The config was not tuned after seeing these results.

## Caveats

* 8 of 18 Java cases (44%) cannot be analyzed standalone, so any score built on this adapter covers only the
  analyzable files and must report how many were skipped. Supplying stubs or a real classpath would raise coverage but
  is not implemented.
* javac runs on untrusted source inside the sandbox with `-proc:none` (no annotation processors); it never executes
  the code.
