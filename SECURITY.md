# Security

## Threat model

Benchmark cases and provider output are **untrusted input**. Submitted code is never executed; it is only read by static-analysis tools, which run in a sandbox.

## What is implemented

- Request validation (Bean Validation) on all write payloads; consistent error responses with no stack traces.
- API-key authentication (`X-API-Key`, constant-time compare) for every non-GET endpoint; stateless, no cookies, so CSRF does not apply.
- Request body limit (64 KiB) and a per-client rate limit. `X-Forwarded-For` is deliberately ignored, so behind a reverse proxy the limit applies per proxy address; put rate limiting at the proxy in that case.
- Dataset loading: case ids restricted to `[A-Za-z0-9_-]`, file paths must be relative with no `..`, resolved real paths must stay inside the dataset root (symlinks included), unknown YAML fields are rejected.
- Static analysis (`LocalStaticAnalysisProvider`): processes started from argument lists (no shell), hard timeout, output size cap, scan files written to a fresh temp directory under the workspace and removed afterwards, file path re-checked against traversal, tool output sanitized (control characters removed, length capped). Container flags: `--network none --read-only --cap-drop ALL --security-opt no-new-privileges --pids-limit --memory --cpus --user 65534`, no `--privileged`.
- Configuration is environment-driven; no secrets in the repository. Responses never contain credentials (no credential field exists in the API).
- Credentials: AES-256-GCM encryption (`REVIEWBENCH_SECRET_KEY`, base64 32 bytes), random IV per value, provider key bound as associated data so a ciphertext cannot be moved to another provider. Write-only through `PUT /api/v1/settings/providers/{key}`; never returned by any endpoint. With no key configured the server refuses to store credentials (409) instead of falling back to plaintext. An environment variable `REVIEWBENCH_PROVIDER_<KEY>_API_KEY` takes precedence over a stored value. All `/api/v1/settings/**` endpoints, including reads, require the API key. **Rotation:** stored values are `v2:<keyId>:...` (keyId = first 8 hex of SHA-256 of the key), so a value states which key wrote it; legacy `v1:` values are still readable. To rotate, set `REVIEWBENCH_SECRET_KEY` to the new key and `REVIEWBENCH_SECRET_KEY_PREVIOUS` to the old one (decrypt-only), restart, call `POST /api/v1/settings/rotate-credentials` (or use the Settings page), then remove the previous key. The rotation is one transaction, so a value that cannot be decrypted aborts it with nothing changed. Losing the key without a previous-key copy makes stored credentials permanently unreadable; there is no recovery.
- Security headers: `X-Content-Type-Options`, `X-Frame-Options: DENY`, and `Content-Security-Policy: default-src 'none'` on API responses. Swagger UI paths get a looser same-origin policy (it cannot render under `default-src 'none'`).

## Checkstyle and SpotBugs

Run through the same sandbox as Semgrep (no network, read-only root, capabilities dropped, non-root, resource limits, timeout), with only the one source file mounted read-only. SpotBugs compiles the file with plain `javac` inside the container, with annotation processing disabled; the code is analyzed, not run. Their XML output is untrusted and parsed with DTDs and external entities disabled (no XXE or entity-expansion attacks), then sanitized and length-capped. Tool messages are capped and stripped of control characters. Backend access to a Docker daemon carries the same root-equivalence caveat as the Semgrep path.

## LLM provider adapter

The OpenAI-compatible adapter sends only the code change (diff and numbered modified file), never ground truth. The base URL is operator configuration, not request input (no SSRF through the API); redirects are not followed; plain `http` is only accepted for loopback hosts when a key is required. Reviewed code is untrusted and may carry prompt injection: it is passed as data with an instruction to ignore embedded instructions, and the **model's reply is also untrusted**, parsed strictly (anything off-schema makes the execution MALFORMED rather than partially accepted), sanitized and size-capped. Error text from the server is redacted of the configured key before it is stored or exported, and auth failures are reported generically. **Note that using a hosted model sends your benchmark code to that third party.**

## Known gaps

- The OpenAI-compatible adapter uses credential storage and has been tested against a fake server and a small local model (see README), not a hosted vendor service.
- Human ratings are attributed to a self-declared name, not an authenticated identity.
- The API key is a single shared secret, not per-user auth. Transport security (TLS) must be provided by the deployment.
- The Docker-sandboxed Semgrep path is covered by unit tests with a fake process runner and by `SemgrepContainerTest`/`SemgrepDatasetRunTest` against the real container; those two skip automatically when the `reviewbench/semgrep:1` image is absent, so CI (which does not build it) skips them. The ruleset's own tests (`providers/semgrep-rules/tests`) are run manually with `semgrep --test`, not in CI.
- Giving the backend access to the Docker socket (needed for static analysis) is equivalent to root on the host. Do not expose such a backend to untrusted users.

## Reporting a vulnerability

Please open a private security advisory on the repository rather than a public issue.
