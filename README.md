# ReviewBench

A benchmarking platform for AI code review tools. It sends the **same** code changes to several review providers, matches their findings against a version-controlled, hand-written ground truth, and reports precision, recall, false-positive behaviour, latency and failures per provider, category and language.

> **Status: Phase 1+.** The pipeline, dataset, metrics, REST API, JSON/CSV reports and a first dashboard work end to end. Actionability scoring and third-party provider adapters are **not built yet** (see [Roadmap](#roadmap)). No real third-party provider has been benchmarked, and none of the numbers you will see out of the box are real provider performance.

## Read this first: synthetic results

Out of the box the only providers are `mock-*` profiles. They replay seeded scenarios derived from the ground truth (e.g. "finds 90% of defects, adds noise") to exercise the pipeline. Every API response, report and dashboard view that includes them is flagged **synthetic**. Do not quote those numbers as provider performance.

The one real tool, `local-semgrep` (Semgrep in a locked-down Docker container with a small custom ruleset), is off by default and needs the scanner image built locally. See [Static analysis](#static-analysis-semgrep). A real run of it over the 36-case dataset (`SemgrepDatasetRunTest`) with the 41-rule ruleset in `providers/semgrep-rules/` found 8 of 28 defects (recall 28.6%) with 1 false positive (precision 88.9%) and 0 of 9 clean cases flagged. That measures this small ruleset on this small, author-written dataset, not Semgrep's ceiling or how it performs on real code. The ruleset deliberately does not cover business logic, edge cases or authorization bugs, and some false-positive guards were added after seeing this dataset's clean cases, so the clean-case result is optimistic.

## Features

- 36-case dataset (27 buggy, 9 clean) across 13 bug categories and Java, Python, JavaScript, TypeScript and Go. Written by the project (AI-assisted) and **reviewed by one person (Vansh, 2026-12-07), who found no problems**; no second reviewer and no external expert review. See `docs/DATASET_GUIDE.md`.
- Pluggable providers (Strategy + Factory); failures, timeouts and malformed output are recorded per case and never abort a run.
- One-to-one finding matching with configurable weights; documented in [`docs/BENCHMARK_METHODOLOGY.md`](docs/BENCHMARK_METHODOLOGY.md).
- Metrics: precision, recall, F1, case-level false-positive rate, severity-weighted recall, critical detection rate, duplicate rate, latency, failure rate (cost metrics when a provider reports cost).
- Reproducible runs: dataset version + content hash, configuration hash, matcher settings and app version stored with every run.
- Downloadable JSON and CSV reports stored per run, with checksum and traceability to the run configuration and dataset hash.
- REST API with validation, pagination, filtering, OpenAPI docs; API-key protected writes, rate and size limits.
- Detailed report page per run (configuration and hashes, detected/missed/false-positive/error lists, breakdowns, variance) and variance across repeats.
- Actionability: an automated heuristic score plus optional human ratings (0-3 per rubric item, from the report page), each stored and labelled separately from the objective metrics.
- History page: F1 trend across runs and a two-run comparison that warns when the runs are not like for like (different dataset, configuration or app version).
- Optional OpenAI-compatible provider adapter (see below).
- Encrypted credential storage (AES-GCM, write-only) and per-provider enable/disable, with a Settings page.
- React dashboard (dark/light): overview, provider comparison, benchmark explorer, execution center, settings.

## Architecture

Spring Boot 3.5 (Java 21) + PostgreSQL (Flyway) backend, React 19 + TypeScript + Vite + Tailwind + Recharts frontend. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Local setup

Requirements: JDK 21, Maven 3.9+, Node 22+, Docker.

```bash
# 1. database
docker compose up -d postgres

# 2. backend (http://localhost:8080)
export REVIEWBENCH_API_KEY=dev-key-change-me       # required to start runs
cd backend && mvn spring-boot:run

# 3. frontend (http://localhost:5173, proxies /api to :8080)
cd frontend && npm ci && npm run dev
```

Then open the UI, go to **Execution center**, enter the API key, pick providers and start a run. Swagger UI: http://localhost:8080/swagger-ui.html.

## Docker setup

```bash
cp .env.example .env     # set REVIEWBENCH_DB_PASSWORD and REVIEWBENCH_API_KEY
docker compose up --build
```

UI on http://localhost:8081, API on http://localhost:8080. Static analysis is disabled in the Compose backend (it would need the host Docker socket, which is root-equivalent).

## Configuration

All via environment variables (see `backend/src/main/resources/application.yml`): `REVIEWBENCH_DB_URL/USER/PASSWORD`, `REVIEWBENCH_API_KEY`, `REVIEWBENCH_SECRET_KEY` (base64, 32 bytes; enables credential storage), `REVIEWBENCH_SECRET_KEY_PREVIOUS` (decrypt-only old key during rotation), `REVIEWBENCH_PROVIDER_<KEY>_API_KEY`, `REVIEWBENCH_DATASET_PATH`, `REVIEWBENCH_WORKSPACE_PATH`, `REVIEWBENCH_CORS_ORIGINS`, `REVIEWBENCH_RATE_LIMIT`, `REVIEWBENCH_LLM_*` (see below), `REVIEWBENCH_STATIC_ENABLED`, `REVIEWBENCH_CHECKSTYLE_ENABLED`, `REVIEWBENCH_SPOTBUGS_ENABLED`, `REVIEWBENCH_SEMGREP_IMAGE`, `REVIEWBENCH_RULES_PATH`.

## Static analysis (Semgrep)

```bash
docker build -t reviewbench/semgrep:1 providers/semgrep     # needs network once
REVIEWBENCH_STATIC_ENABLED=true mvn -f backend/pom.xml spring-boot:run
```

Scans run with `--network none`, read-only root filesystem, all capabilities dropped, non-root user and resource limits. Rules live in `providers/semgrep-rules/` (see its README for coverage and gaps); run the rules' own tests with `semgrep --test` against `providers/semgrep-rules/tests/`.

## OpenAI-compatible provider (optional)

One adapter covers any server that speaks the chat-completions protocol: OpenAI, gateways, or a **local Ollama/vLLM** (free, no paid API). It is off until you set a base URL.

```bash
# Local, free: Ollama (no key needed)
REVIEWBENCH_LLM_BASE_URL=http://localhost:11434/v1 REVIEWBENCH_LLM_MODEL=qwen2.5-coder REVIEWBENCH_LLM_REQUIRE_KEY=false
# Hosted: key via env var (REVIEWBENCH_PROVIDER_<NAME>_API_KEY) or the encrypted Settings page
REVIEWBENCH_LLM_BASE_URL=https://api.openai.com/v1 REVIEWBENCH_LLM_MODEL=<model> REVIEWBENCH_PROVIDER_LLM_OPENAI_COMPATIBLE_API_KEY=...
```

Optional `REVIEWBENCH_LLM_NAME` (provider key, default `llm-openai-compatible`), `REVIEWBENCH_LLM_PRICE_IN_PER_1K` / `_OUT_PER_1K` (enables cost metrics from the token usage the server reports), `REVIEWBENCH_LLM_JSON_MODE`, `REVIEWBENCH_LLM_TIMEOUT_SECONDS`.

**Status.** Tested against an in-process fake server (`OpenAiCompatibleProviderTest`, `LlmProviderIntegrationTest`: request shape, auth header, parsing, malformed/slow/failing responses, credential handling) **and** against a real local model: `qwen2.5-coder:1.5b` served by Ollama 0.40.19 in Docker (`LiveOllamaRunTest`, skipped unless that server is up). It has **not** been run against OpenAI or any hosted vendor, so hosted behaviour (output-format compliance, rate limits, pricing/cost reporting) is unverified.

One real run over all 36 cases (a 1.5B-parameter model on CPU, JSON mode on, temperature 0):

| statuses | TP / FP / FN | clean cases flagged | precision | recall | avg latency |
|---|---|---|---|---|---|
| 36 OK, 0 failures | 2 / 24 / 26 | 6 of 9 | 7.7% | 7.1% | about 6.5 s per case |

The adapter did its job (every call produced parseable output and reported token usage); the low scores are the small model's. The 2 hits (a SQL injection and a swallowed exception) were correct and clearly worded. A second identical run gave 23 false positives (precision 8.0%) with the same 2 true positives, so even at temperature 0 results vary slightly between runs. This is a single pair of runs of a non-deterministic model on a small author-written dataset: use `repeats > 1` and read variance on the report page before drawing conclusions. To reproduce: `docker run -d --name reviewbench-ollama -p 127.0.0.1:11434:11434 -v reviewbench-ollama:/root/.ollama ollama/ollama`, `docker exec reviewbench-ollama ollama pull qwen2.5-coder:1.5b`, then `mvn -f backend/pom.xml test -Dtest=LiveOllamaRunTest`.

## Checkstyle and SpotBugs (optional, Java only)

Two more sandboxed local tools, off by default. Build their images once (needs network), then enable them:

```bash
docker build -t reviewbench/checkstyle:1 providers/checkstyle
docker build -t reviewbench/spotbugs:1 providers/spotbugs
REVIEWBENCH_CHECKSTYLE_ENABLED=true REVIEWBENCH_SPOTBUGS_ENABLED=true mvn -f backend/pom.xml spring-boot:run
```

Providers `local-checkstyle` (Checkstyle 14.5.0, curated bug-oriented config) and `local-spotbugs` (SpotBugs 4.10.5 + FindSecBugs 1.14.0). Real run over the 18 Java cases (`JavaToolsDatasetRunTest`; the other 18 cases are skipped, not scored):

| | analyzed | findings matched / wrong | note |
|---|---|---|---|
| Checkstyle | 18 of 18 | 1 true positive, 0 false positives | mostly a hygiene tool; finds almost no real defects |
| SpotBugs | 10 of 18 | 1 true positive, 3 false positives | 8 files do not compile standalone |

**SpotBugs limitation:** it needs bytecode, and each case is a single file importing classes we do not have, so only files that compile with plain `javac` and no classpath can be analyzed. The rest are recorded as `NOT_ANALYZED`, counted as failures (the defects count as misses), and never as "no findings". Compiling with Eclipse's lenient mode was rejected: it replaces any method touching an unresolved type with `throw new Error(...)`, so SpotBugs would see hollow code and report a false clean. These numbers describe tool and dataset limits, not the tools' quality on real projects.

## How to execute a benchmark

UI: Execution center. API:

```bash
curl -X POST localhost:8080/api/v1/benchmarks/run -H "X-API-Key: $REVIEWBENCH_API_KEY" \
  -H 'Content-Type: application/json' -d '{"providers":["mock-thorough","mock-silent"],"repeats":1}'
curl localhost:8080/api/v1/benchmarks/1/comparison
```

## How to interpret results

- **Precision**: of what the provider reported, how much was a real defect. **Recall**: of the real defects, how many it found. **F1** combines them.
- **False-positive rate** here is *case-level*: the share of clean cases on which the provider reported anything.
- A "—" means *undefined* (e.g. precision when a provider reported nothing), not zero.
- Failed and timed-out calls count as misses and are shown in the failure rate. Unsupported languages are skipped and excluded from scoring.
- With 36 cases, small differences are noise. See the limitations in the methodology document.

## Adding providers and cases

See [`CONTRIBUTING.md`](CONTRIBUTING.md) and [`docs/DATASET_GUIDE.md`](docs/DATASET_GUIDE.md).

## Testing

Frontend accessibility is checked with axe: automated tests over every page and its error and empty states (`src/test/a11y.test.tsx`), plus a real-browser colour-contrast pass over all pages in both themes (axe-core run in headless Edge; zero violations when last run). That is an automated check only, not a manual screen-reader or keyboard audit.

```bash
cd backend && mvn test        # unit tests + Testcontainers integration tests (needs Docker)
cd frontend && npm test
```

## Roadmap

Not yet implemented: runtime provider registration, model-graded (LLM-as-judge) actionability, inter-rater agreement for human ratings, analysis of non-compiling files by SpotBugs, verified use of a real external provider (the adapter exists but has only run against a fake server).

## Docs

[Architecture](docs/ARCHITECTURE.md) · [Methodology](docs/BENCHMARK_METHODOLOGY.md) · [Dataset guide](docs/DATASET_GUIDE.md) · [API](docs/API_DOCUMENTATION.md) · [Security](SECURITY.md) · [Contributing](CONTRIBUTING.md)
