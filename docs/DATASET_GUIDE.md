# Dataset Guide

The benchmark dataset lives in `dataset/` and is version-controlled. The backend loads it with `DatasetLoader`; no application code changes are needed to add cases or languages.

## Layout

```
dataset/
  dataset.yaml                 name, version, description
  cases/RB-0001/
    case.yaml                  metadata + ground truth
    original/<basename>        file before the change
    modified/<basename>        file after the change
    change.diff                unified diff (a/<filePath> -> b/<filePath>)
  tools/
    build_cases.py             generates cases/ from compact definitions
    validate.py                integrity checks
    casekit.py, cases_*.py     case definitions
```

`cases/` is generated output but is committed, so the dataset is reviewable as plain files. Edit the definitions in `tools/cases_*.py` and re-run `python dataset/tools/build_cases.py`, or author case directories by hand following the schema below.

## case.yaml schema

Unknown fields are rejected by the loader.

| Field | Notes |
|---|---|
| `id` | Must equal the directory name; `[A-Za-z0-9_-]`, max 64 chars |
| `language` | Lowercase: `java`, `python`, `javascript`, `typescript`, `go`, or a new one |
| `category` | `BugCategory` name, e.g. `SQL_INJECTION`, `RACE_CONDITION`, `OTHER` |
| `severity` | `LOW`, `MEDIUM`, `HIGH`, `CRITICAL` |
| `clean` | `true` when the change has no known defect |
| `description` | Neutral, PR-style summary of the change (does not name the bug) |
| `filePath` | Relative, forward slashes, no `..`; `original/` and `modified/` use its basename |
| `explanation`, `remediation` | Human explanation and expected fix |
| `expectedFindings` | List (empty for clean cases) of `lineStart`, `lineEnd`, `category`, `severity`, `message`, `rootCause`, `remediation` |
| `verifiedBy`, `verifiedAt` | Verification record (see Verification status) |

Providers only receive language, file path, original code, modified code and the diff. Category, severity, description and expected findings are never sent to providers.

## Line-number convention

`lineStart` and `lineEnd` are 1-based, inclusive, and refer to the **modified** file. The generator computes them from an `anchor` snippet that must occur exactly once in the modified code, and fails if it is missing or ambiguous. Point the anchor at the line where the defect manifests (the dereference, the concatenation, the removed lock), not at an unrelated nearby line.

## Clean-case policy

Clean cases measure false positives. Each one is a realistic change that touches a risk area but is correct: a closed `switch` feeding an `ORDER BY`, try-with-resources refactors, atomic `merge` replacing a lock, masked e-mail logging, `yaml.safe_load`, validated redirects. Rules:

- `clean: true` and `expectedFindings: []`.
- The change must be genuinely safe, not merely "no bug we thought of". Explain why in `explanation`.
- Each clean case counts as one negative opportunity in the false-positive rate (see `BENCHMARK_METHODOLOGY.md`).

## Adding a case

1. Pick the next free id (`RB-00NN`).
2. Write `original` and `modified` code (roughly 15-60 lines, realistic, compilable-looking). The defect must be introduced by the change. Do not hint at the answer in comments or identifiers.
3. Add the definition in `tools/cases_*.py` (use `case(...)` / `clean_case(...)` and `finding(...)` from `casekit.py`) and run `python dataset/tools/build_cases.py`. Ids are assigned in definition order (buggy first, then clean), so appending buggy cases renumbers clean ones; do this before publishing results against a dataset version, and bump `version` in `build_cases.py` whenever case content changes.
4. Run `python dataset/tools/validate.py`.
5. Get someone other than the author to review the ground truth before it is treated as verified, and record them in `verifiedBy`.

New languages need no code changes; add cases with the new `language` value.

## Verification status

Dataset version 1.0.1: every case carries `verifiedBy: "Vansh"` and `verifiedAt: "2026-12-07"`. The ground truth was written by the project authors (AI-assisted), checked mechanically (line ranges, schema, diff generation), and then reviewed by one person who found no problems. This is **single-reviewer verification**: there is no second reviewer, no recorded checklist, and no external expert. Treat results as indicative, not definitive.

Version 1.0.0 (same cases) carried `ReviewBench authors (pending independent review)`. Runs made on 1.0.0 stay linked to that version's content hash; the History page warns when runs span both.

**Changing `verifiedBy`/`verifiedAt` or any case file changes the content hash, so it needs a new `version` in `dataset/dataset.yaml`** (generated from `dataset/tools/build_cases.py`). Only record a reviewer who actually reviewed the cases.

The content hash ignores line-ending differences (CRLF vs LF), and `.gitattributes` pins dataset files to LF, so a Windows clone and a Linux clone hash identically.

## Known limitations

- Cases are synthetic, self-contained files, not mined from real repositories.
- Almost all buggy cases have one expected finding (RB-0024 has two). Real changes often contain several issues and unlabeled issues may exist, so a provider flagging a real but unlisted problem is counted as a false positive.
- Java is over-represented (13 of 27 buggy cases).
- Severity and category labels are the authors' judgment.
