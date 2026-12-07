# ReviewBench Semgrep ruleset

41 rules in `java.yaml`, `python.yaml`, `javascript.yaml` (also applies to TypeScript) and `go.yaml`. Every rule carries `reviewbench_category` and `reviewbench_severity` metadata, which the provider uses to map findings onto the benchmark taxonomy (`SemgrepOutputParser`). A rule without `reviewbench_category` is reported as `OTHER` and will almost never match ground truth.

## How the rules were written

From general knowledge of vulnerable patterns (string-built SQL, `pickle.loads`, empty `catch`, unbounded static caches, N+1 queries, check-then-act on shared maps, and so on), not by fitting individual dataset cases. Some guards were added after a rule fired on pre-change or clean dataset code (e.g. skip logging calls whose argument is masked, skip `Optional.get()` after an `isEmpty()` guard, skip path joins in methods that reject `..`). Those guards are general (a reviewer would exempt the same code), but they were found by looking at this dataset, so see the caveat below.

## Tests

`tests/` holds one annotated file per language (`// ruleid:` / `// ok:`). Each of the 41 rules has at least one positive and one negative case. Run them in the same image the provider uses:

```bash
cp -r providers/semgrep-rules /tmp/work
docker run --rm --network none -v /tmp/work:/work -v <any-dir>:/src:ro -w /work \
  reviewbench/semgrep:1 semgrep --test --config /work /work/tests
```

(The extra `/src` mount is only there because Semgrep refuses to start in Docker without a code volume.)

## Categories deliberately NOT covered

- **BUSINESS_LOGIC**: no pattern distinguishes a wrong discount order or a wrong threshold from a right one.
- **EDGE_CASE**: empty input, off-by-one, overflow and similar defects depend on intent. One rule would be either noise or fitted to a single case.
- **BROKEN_AUTHORIZATION**: missing ownership checks depend on the application's own access model. A generic rule cannot tell which endpoint needs which check.

These stay at 0% recall for this tool on purpose; inventing rules for them would only produce false positives or tuned-to-the-test results.

Also partial: **MEMORY_LEAK** (only `static` collections and module-level UPPER_CASE globals, not instance-field caches), **RESOURCE_LEAK** (a fixed list of common constructors), **RACE_CONDITION** (a few syntactic shapes). TypeScript has no rules of its own beyond the shared JS ones.

## Measured results (real container, via `SemgrepDatasetRunTest`)

| | tp | fp | fn | clean cases flagged |
|---|---|---|---|---|
| Original six-rule starter set | 1 | 0 | 27 | 0 / 9 |
| This ruleset | 8 | 1 | 20 | 0 / 9 |

Recall 28.6%, precision 88.9%. Pre-change (`original/`) code: 0 findings. The single false positive is a real check-then-act on a `ConcurrentHashMap` in a case whose ground truth is a memory leak; the memory-leak rule does not cover instance fields, so that case still counts as missed.

## Caveats

- The 36-case dataset was written by this project and is small. The numbers show that the rules fire on the shapes they target and stay quiet on the clean cases here. They do not show how the rules perform on real code.
- Some false-positive guards were chosen after seeing this dataset's clean code, so the 0/9 figure is somewhat optimistic. Treat the results as a pipeline demonstration, not a statement about Semgrep as a tool.
- Rules are syntactic, so they miss anything that needs data-flow across files or functions.
