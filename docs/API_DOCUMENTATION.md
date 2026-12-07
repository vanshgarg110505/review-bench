# API

Base path `/api/v1`. Interactive docs: `/swagger-ui.html` (OpenAPI JSON at `/v3/api-docs`). Endpoints are grouped by tag, and the **Authorize** button takes the `X-API-Key` so protected calls can be tried from the page.

**Auth.** `GET` endpoints are public. Anything else requires the header `X-API-Key: <REVIEWBENCH_API_KEY>`. If the key is unset on the server, all write endpoints return 401. Missing or wrong keys return `401`. The key is compared in constant time.

**Errors** share one shape:

```json
{ "timestamp": "...", "status": 400, "error": "Bad Request", "message": "Validation failed",
  "path": "/api/v1/benchmarks/run", "details": ["repeats: must be less than or equal to 20"] }
```

**Pagination.** `?page=0&size=20` (size capped at 100). Paged responses: `{ items, page, size, totalItems, totalPages }`.

**Limits.** Request bodies over 64 KiB get `413`. Rate limit per client address: `REVIEWBENCH_RATE_LIMIT` writes/minute, 10× that for reads; exceeded gives `429` with `Retry-After`.

| Method | Path | Notes |
|---|---|---|
| GET | `/providers` | Registered providers: `key, displayName, kind, synthetic, version`. Never returns credentials. |
| GET | `/datasets` | Loaded dataset: name, version, content hash, case counts. |
| GET | `/datasets/{id}/cases` | Filters: `language, category, severity, clean`; paged. |
| GET | `/datasets/{id}/cases/{caseKey}` | Full case including code, diff and expected findings. |
| GET | `/benchmarks` | Runs, newest first; paged. |
| POST | `/benchmarks/run` | **Auth.** Body below. `202` with `{id, status}`; the run executes in the background. |
| GET | `/benchmarks/{id}` | Status, progress, configuration, dataset hash, warnings, `synthetic` flag. |
| GET | `/benchmarks/{id}/results` | Per-provider metrics; `?scope=OVERALL|CATEGORY|LANGUAGE|REPEAT` (REPEAT rows exist only when the run had `repeats > 1`). Includes `actionabilityHeuristic` / `actionabilityTruePositives`, an automated heuristic documented in the methodology, not a human judgement. |
| GET | `/benchmarks/{id}/variance` | Per provider: n, mean, sample standard deviation, min and max of precision, recall, F1, false-positive rate, failure rate and latency across the repeats. Empty when the run had no repeats. |
| GET | `/benchmarks/{id}/comparison` | Overall metrics ranked by F1, with a note when synthetic providers are included. |
| GET | `/benchmarks/{id}/executions` | Per-case executions (status one of OK, TIMEOUT, ERROR, UNAVAILABLE, MALFORMED, NOT_ANALYZED, SKIPPED) with findings and outcome (`TRUE_POSITIVE`, `FALSE_POSITIVE`, `DUPLICATE`). Filters: `provider`, `status`; paged. |
| GET | `/analytics/overview` | Aggregate dashboard numbers. |
| GET | `/benchmarks/compare?base=&other=` | Per-provider metric deltas (other minus base) between two completed runs. `comparable` is true only when dataset hash, configuration hash and app version all match; otherwise `warnings` explain why. A delta is `null` when either side is undefined. |
| GET | `/analytics/providers` | Per provider across all completed runs: number of runs, latest run and F1, unweighted mean precision/recall/F1/failure rate/latency, best and worst F1. Undefined values are skipped (a metric undefined in every run stays `null`). `note` flags synthetic providers and runs that differ in dataset or configuration. |
| GET | `/analytics/history?provider=&limit=` | Overall metrics per provider for the most recent completed runs (default 50, max 200), oldest first, with warnings when runs span different datasets or configurations. |
| GET | `/reports/{runId}` | Stored JSON report for a completed run (id = run id). `?download=true` sets an attachment header. Response header `X-Report-Checksum` is the SHA-256 of the stored payload. |
| GET | `/reports/{runId}/findings.csv` | One row per reported finding (TRUE_POSITIVE / FALSE_POSITIVE / DUPLICATE), missed defect (FALSE_NEGATIVE) and failed execution (EXECUTION_ERROR). |
| GET | `/reports/{runId}/metrics.csv` | Metrics per provider and scope (OVERALL, CATEGORY, LANGUAGE). |

`POST /benchmarks/run`:

```json
{ "providers": ["mock-thorough"], "categories": ["SQL_INJECTION"], "languages": ["java"],
  "caseIds": ["RB-0001"], "repeats": 1, "parallelism": 4, "timeoutSeconds": 60 }
```

Only `providers` is required. Unknown providers, or filters that select no cases, return `400`.

## Human ratings (qualitative)

| Method | Path | Notes |
|---|---|---|
| GET | `/benchmarks/{id}/rating-queue?provider=&unratedOnly=&page=&size=` | Reported findings (true positives, false positives, duplicates) with any existing ratings. |
| PUT | `/findings/{findingId}/rating` | **Auth.** Body `{reviewer, specificity, location, explanation, remediation, notes?}`, scores 0-3, reviewer 1-64 chars of letters, digits, space and `._'-`. Upserts the rating for that reviewer. |
| GET | `/benchmarks/{id}/human-ratings` | Per provider: findings rated, ratings, reviewers, findings with more than one reviewer, mean per item and overall (0-1). Carries a `note` that this is qualitative. |

## Settings (API key required, including GET)

| Method | Path | Notes |
|---|---|---|
| GET | `/settings` | `credentialStorageEnabled`, read-only execution limits, and per-provider state: `enabled`, `usesCredential`, `hasStoredCredential`, `credentialFromEnvironment`, `configured`, `configVersion`. Never contains a credential. |
| PUT | `/settings/providers/{key}` | Body `{enabled?, credential?, clearCredential?}`. `credential` is 8-512 chars with no control characters, only accepted for `EXTERNAL` providers. Each change inserts a new `provider_configuration` version. Returns 409 if the server has no `REVIEWBENCH_SECRET_KEY`. |

| POST | `/settings/rotate-credentials` | Re-encrypts every stored credential (all versions) with the current key in one transaction; nothing changes if any value cannot be decrypted (409). Returns `{currentKeyId, total, rotated, alreadyCurrent}`. Never returns secrets. |

Disabled providers are rejected by `POST /benchmarks/run` with 400.

## Not implemented yet

`POST /providers` (registering new providers at runtime; providers are configured through environment variables and the Settings page instead).

## Reports

The JSON report is generated once, when a run completes, and stored with a checksum, so later downloads are byte-identical. It contains run metadata (configuration and its hash, app version, warnings), dataset name/version/content hash, provider details, all metrics, every execution with its findings, and separate lists of false positives, false negatives (with reason `NOT_DETECTED` or `EXECUTION_<STATUS>`) and execution errors. It carries no generation timestamp in the payload. CSV text from providers is prefixed with `'` when it starts with `=`, `+`, `-`, `@` or a tab to prevent spreadsheet formula injection.
