# Contributing

## Setup

Requirements: JDK 21, Maven 3.9+, Node 22+, Docker (Postgres, Testcontainers, static analysis).

```bash
docker compose up -d postgres
cd backend && mvn test            # unit + Testcontainers integration tests
cd ../frontend && npm ci && npm test && npm run build
```

## Adding a benchmark case

See `docs/DATASET_GUIDE.md`. Cases are generated from definitions in `dataset/tools/`; run the generator and `dataset/tools/validate.py`, then `mvn test` (the dataset tests check structure, line ranges, and that nothing leaks to providers). Changing the content of a published dataset version requires bumping `version` in `dataset/dataset.yaml`.

## Adding a provider

1. Implement `CodeReviewProvider` (throw `ProviderException` with the right `Kind` on failure; never return fabricated results).
2. Declare accurate `ProviderCapabilities` (languages, `synthetic`, network/Docker needs).
3. Register it in `ProviderFactory`, driven by environment-based configuration. No keys in code or config files.
4. External services should implement `ExternalProviderAdapter`, and only be claimed to work once covered by tests against recorded or mocked responses.
5. Add tests for success, timeout, unavailable and malformed-output paths. If a tool cannot always analyze its input, throw `ProviderException` with `Kind.NOT_ANALYZED` instead of returning an empty result.

## Rules

- Never commit benchmark results as if real; synthetic providers must stay flagged.
- Metric changes need tests for zero-denominator cases and an update to `docs/BENCHMARK_METHODOLOGY.md`.
- Keep PRs focused; run the backend and frontend test suites before opening one.
