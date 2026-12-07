# Architecture

One Spring Boot application (package-per-module, dependencies pointing inward) plus a React SPA, backed by PostgreSQL.

```
React SPA ──REST──> controllers (DTOs, validation, API-key auth, rate limit, size limit)
                        │
              benchmark: RunService (lifecycle + persistence), QueryService (read side)
                        │
              execution: ParallelBenchmarkExecutor  (timeouts, failure capture, repeats)
               │              │                 │
        provider (Strategy)  dataset          evaluation (normalize + one-to-one match)
        Mock / LocalStatic    loader/service        │
        ExternalProviderAdapter                 metrics (calculators + aggregation)
               │
        PostgreSQL via Spring Data JPA + Flyway
```

| Package | Responsibility |
|---|---|
| `common` | Domain records (`CodeChange`, `Finding`, `ReviewResult`, …), error types, web error handling, security filters |
| `provider` | `CodeReviewProvider` (Strategy), `ProviderFactory` (Factory + registry), `MockReviewProvider`, `LocalStaticAnalysisProvider` (Semgrep), `CheckstyleProvider` and `SpotBugsProvider` (share `SandboxedJavaTool`), `OpenAiCompatibleProvider` (an `ExternalProviderAdapter`) |
| `dataset` | `DatasetLoader` (validated, path-safe), `DatasetService` (immutable-version sync into the DB) |
| `evaluation` | `FindingMatcher`, `MatchingBenchmarkEvaluator`, `MatcherConfig` |
| `metrics` | `MetricCalculator`, `SummaryAggregator`, `ProviderSummary`, `ActionabilityScorer` (heuristic), `RepeatStats` (variance) |
| `execution` | `BenchmarkExecutor`, `ParallelBenchmarkExecutor`, `BenchmarkConfiguration` |
| `benchmark` | JPA entities/repositories, `RunService`, `QueryService`, `HistoryService` (trends and run diffs), `HumanRatingService` (qualitative ratings), REST controllers and DTOs |
| `configuration` | Typed properties, Spring Security setup, provider settings, credential store and key rotation |
| `reporting` | `ReportService` (stored JSON report, CSV exports), `CsvWriter` |

## Key decisions

- **Providers never see ground truth.** `CodeChange` has no such fields.
- **Failures are data.** Each provider call runs on its own virtual thread with a timeout; outcomes are `OK/TIMEOUT/ERROR/UNAVAILABLE/MALFORMED/SKIPPED`, all persisted.
- **Single run worker.** Runs execute one at a time on a bounded queue so timings are not distorted by concurrent runs.
- **Entities use plain foreign-key ids**, not object graphs, to keep aggregation queries explicit and avoid lazy-loading surprises.
- **Dataset immutability.** (name, version) is tied to a content hash; changed content under the same version aborts startup.
- **Static analysis is sandboxed** in a throwaway Docker container: `--network none`, read-only root, all capabilities dropped, `no-new-privileges`, non-root user, memory/CPU/pid limits, timeout. Submitted code is only read by the scanner, never executed. The backend needs access to a Docker daemon for this, which is root-equivalent on the host, so it is off by default in Compose.

## Database

Tables: `provider`, `provider_configuration`, `benchmark_dataset`, `benchmark_case`, `ground_truth_finding`, `benchmark_run`, `benchmark_execution`, `review_finding`, `evaluation_result`, `benchmark_report` (see `V1__init.sql`). All carry `created_at/updated_at/created_by`, with FK, unique and check constraints and indexes. `provider_configuration` is an append-only version history (highest version wins) holding the enabled flag and the AES-GCM encrypted credential; `benchmark_report` stores one immutable JSON report per completed run.

```
benchmark_dataset 1─* benchmark_case 1─* ground_truth_finding
benchmark_run *─1 benchmark_dataset
benchmark_run 1─* benchmark_execution *─1 benchmark_case, *─1 provider
benchmark_execution 1─* review_finding *─0..1 ground_truth_finding
benchmark_run 1─* evaluation_result *─1 provider
benchmark_run 1─0..1 benchmark_report
provider 1─* provider_configuration
```
