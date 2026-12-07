# Benchmark methodology

This document describes exactly how ReviewBench turns provider output into numbers. Everything here is implemented in `backend/src/main/java/com/reviewbench/{evaluation,metrics}` and covered by unit tests.

## 1. Inputs

- **Dataset**: version-controlled cases in `dataset/`. Each case has original code, modified code, a git diff and zero or more expected findings (ground truth). A case with no expected findings is a *clean* case.
- **Provider input** (`CodeChange`): case key, language, file path, original code, modified code and diff. Ground truth, category, severity and explanations are never sent to providers (enforced by the record's shape and by `DatasetLoaderTest`).
- **Line numbers** in ground truth and in provider findings refer to the *modified* file.

## 2. Normalization

Every provider finding is converted to a common `Finding`: file path, line range, category (fixed taxonomy), severity (LOW/MEDIUM/HIGH/CRITICAL), message, optional root cause and suggestion.

- Paths are trimmed, `\` becomes `/`, leading `./` and `/` are removed.
- Unknown categories map to `OTHER`; a missing severity is treated as MEDIUM.
- Output from tools is treated as untrusted: control characters are stripped and text is length-capped.
- Output that cannot be parsed marks the execution `MALFORMED`; it is not silently dropped.

## 3. Matching

For each case, provider findings are matched to ground-truth findings **one-to-one**.

1. A pair is a *candidate* only if the normalized file paths are equal **and** the line ranges are within `lineTolerance` lines (default 5) of each other.
2. Candidates get a weighted score in [0, 1]:

   | Component | Default weight | Definition |
   |---|---|---|
   | Category | 0.30 | 1 if equal, else 0 |
   | Line proximity | 0.30 | 1 if ranges overlap; decays linearly to 0 across the tolerance |
   | Description / root cause | 0.25 | Jaccard similarity of lower-cased content tokens (stop words and tokens ≤ 2 chars removed) |
   | Severity | 0.15 | 1 − (ordinal distance / 3) |

3. Candidates below `minScore` (default 0.50) are discarded.
4. Remaining pairs are sorted by score (ties broken by provider index, then truth index) and assigned greedily; each side can be used once.

Weights, tolerance and threshold are stored with every run (`config_json`), so a result can be re-derived.

### Outcome per provider finding

- **True positive (TP)**: matched to a ground-truth defect.
- **Duplicate**: unmatched, but would have matched a defect that another finding already claimed. Counted in the duplicate rate and **not** as a false positive.
- **False positive (FP)**: any other unmatched finding.
- **False negative (FN)**: a ground-truth defect with no match.

## 4. Metrics

All ratios are `null` ("undefined", shown as "—") when the denominator is zero. They are never reported as 0.

| Metric | Formula |
|---|---|
| Precision | TP / (TP + FP) |
| Recall | TP / (TP + FN) |
| F1 | 2TP / (2TP + FP + FN) (equal to the harmonic mean of precision and recall) |
| False-negative rate | FN / (TP + FN) |
| **False-positive rate** | clean cases with ≥ 1 reported finding / clean cases |
| Severity-weighted recall | Σ weight of found defects / Σ weight of all defects, weights 1/2/4/8 |
| Critical detection rate | found CRITICAL defects / all CRITICAL defects |
| Duplicate rate | duplicates / all reported findings |
| Average latency | mean wall-clock ms over scored executions (including failures) |
| Failure rate | failed executions / scored executions |
| Cost per review | mean reported cost over executions that report one; **empty for synthetic providers** |
| Cost per true positive | total reported cost / TP |

### The negative unit

The textbook `FP / (FP + TN)` needs a defined set of "negative opportunities". ReviewBench defines one **negative opportunity = one clean case**. A true negative is a clean case on which the provider reported nothing. The false-positive rate is therefore a case-level rate. Finding-level false positives still lower precision, including those raised on buggy cases.

### Failures and skips

- `TIMEOUT`, `ERROR`, `UNAVAILABLE` and `MALFORMED` executions are stored with their error. For scoring, the provider delivered nothing, so each ground-truth defect in that case counts as a false negative. The failure rate is reported alongside.
- `NOT_ANALYZED` means the tool could not examine the input (SpotBugs needs compilable code). It is a failure: counted in the failure rate, with every defect in the case counted as a miss. It is never treated as "the tool found nothing".
- A failed, timed-out or not-analyzed execution on a **clean** case is not a true negative, so it does not count as a negative opportunity in the false-positive rate (otherwise a tool that crashes on everything would look perfectly precise).
- `SKIPPED` means the provider does not declare support for the case's language. These executions are stored and counted separately, and excluded from scoring.

## 5. Objective vs. heuristic vs. qualitative

All metrics in section 4 are **objectively measured** from stored findings and ground truth.

**Actionability (heuristic, automated).** A separate score in [0, 1], stored and displayed as "actionability (heuristic)" and never mixed into precision/recall/F1. It is *not* a human or model judgement: it only checks whether a finding contains the ingredients a developer needs. Each finding gets the mean of four components:

| Component | 1.0 | 0.5 | 0 |
|---|---|---|---|
| Specificity | message ≥ 8 words naming something concrete (backticked term, identifier or call) | ≥ 8 words, generic but not boilerplate | shorter, or boilerplate ("consider improving readability") |
| Location | lines overlap the real defect | decays linearly to 0 at 5 lines away | no matching defect (a false positive points at nothing real) |
| Explanation | root cause of ≥ 5 words | message alone ≥ 12 words | otherwise |
| Remediation | ≥ 4 words containing an action verb | ≥ 4 words without one (0.25 for 1-3 words) | no suggestion |

Two aggregates are reported per provider: over *all* reported findings (false positives drag it down) and over *true positives only*. **Limits:** the text components reward verbose, formulaic output and cannot tell whether advice is correct, so a confidently wrong fix can score 1.0. Treat it as a coarse completeness signal. **Human ratings (qualitative).** Reviewers can rate any reported finding 0-3 on the same four items (specificity, location, explanation, remediation) from the report page. Ratings are stored in their own table (`finding_rating`), one per finding per reviewer name (re-rating updates it), and reported by `GET /benchmarks/{id}/human-ratings` as means scaled to 0-1 with the number of findings rated and reviewers. They are **never** mixed into precision/recall/F1 or the automated heuristic, and every response carries a note saying so. Limits: reviewer names are self-declared (the API key is shared, so it cannot identify a person); there is no inter-rater agreement statistic, so findings rated by one reviewer are anecdotal; raters see the provider's name, so blinding is not enforced. Model-graded ("LLM as judge") usefulness is not implemented.

**Variance across repeats.** With `repeats > 1`, each repeat is also scored on its own (scope `REPEAT`). `GET /benchmarks/{id}/variance` reports, per provider and metric, n, mean, sample standard deviation (n-1), min and max over the repeats. Undefined values are excluded from n rather than counted as 0, and a single observation has no standard deviation. This captures repeat-to-repeat noise of a non-deterministic provider only; it does **not** capture the uncertainty from the small dataset (a different set of 36 cases could rank providers differently). Mock providers are deterministic, so their spread is zero by construction.

## 6. Reproducibility

A run records: dataset name, version and content hash (SHA-256 over all case files), the full execution configuration and its hash, matcher settings, and application version. A published dataset version is immutable; the backend refuses to start if the same name and version has different content.

Providers that are non-deterministic need `repeats > 1`. Repeated executions are stored separately (`repeat_index`) and currently aggregated together; variance reporting across repeats is not implemented yet.

**Comparing runs.** `GET /benchmarks/compare` and the History page flag a pair of runs as like-for-like only when dataset content hash, configuration hash and application version are all equal. Deltas are in percentage points and are `null` (shown as a dash) when either side is undefined. With 36 cases and no variance estimate, small deltas should not be read as real improvement or regression.

## 7. Synthetic providers

`mock-*` providers replay scenarios generated from ground truth with a seeded random generator (recall and noise rates fixed per profile). They exist to test the pipeline and UI. Their results are flagged `synthetic` in the database, API, UI and reports, and **must not be cited as provider performance**.

## 8. Limitations

- **Text similarity is lexical.** Paraphrased descriptions can score low; the category and line components usually carry a correct match above the threshold, but a finding with the wrong category and different wording will not match.
- **Greedy assignment** is not globally optimal; for cases with several close-together defects a different pairing could give a higher total score.
- **Line tolerance** can match a finding to a neighbouring defect in dense code.
- **Category mapping** of third-party tools into this taxonomy is approximate. Semgrep rules here carry explicit `reviewbench_category` metadata; findings from rules without it are `OTHER` and rarely match.
- **Dataset size and authorship.** The shipped dataset (version 1.0.1) is small and was written by the project authors (AI-assisted). It was reviewed by one person, Vansh, on 2026-12-07, who found no problems (`verifiedBy`/`verifiedAt` record this). That is a single reviewer without a second opinion, and the depth of the review is not recorded. Differences between providers on 36 cases are not statistically significant; treat results as indicative.
- **Clean cases** only measure false positives on the specific code shown.
- **Single-file cases** do not test cross-file reasoning.
- **Semgrep (the only local tool)** ships with a 41-rule custom ruleset written for general vulnerable patterns (not per case). It leaves business logic, edge cases and most authorization bugs uncovered by design. It was tuned after seeing the dataset's clean cases to avoid false positives, so its false-positive rate here is optimistic. Its recall reflects this ruleset, not Semgrep's ceiling.
