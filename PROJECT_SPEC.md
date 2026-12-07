# PROJECT: ReviewBench
## AI-Powered Code Review Benchmarking Platform

Act as a Senior Software Architect, Staff Backend Engineer, AI Evaluation Engineer, and Senior Frontend Developer.

Your task is to design and implement a production-quality application called **ReviewBench**.

This project is intended to demonstrate strong software engineering skills, system design capabilities, backend development, benchmarking methodology, testing discipline, and an understanding of the risks associated with AI-powered code reviews.

Do not build a basic CRUD application. Build a real benchmarking platform that can objectively evaluate and compare multiple code review providers.

---

# 1. PRODUCT OBJECTIVE

Build a platform that evaluates the effectiveness of AI code review providers by submitting identical code changes to different providers and comparing their findings against a verified ground-truth dataset.

The platform must answer:

- Which provider identifies the most genuine bugs?
- Which provider produces the fewest false positives?
- Which provider misses critical vulnerabilities?
- Which provider provides the most actionable feedback?
- How consistent are the review results?
- How long does each provider take?
- What is the cost per review?
- How well does each provider perform across different bug categories and programming languages?

The benchmark must be reproducible, transparent, and evidence-based.

The system must not favor any particular provider.

---

# 2. TECHNOLOGY STACK

Backend:
- Java 21
- Spring Boot 3.x
- Spring Web
- Spring Data JPA
- Spring Validation
- Spring Security where authentication is implemented
- Maven
- PostgreSQL

Frontend:
- React
- TypeScript
- Vite
- Tailwind CSS
- Recharts
- React Router

Testing:
- JUnit 5
- Mockito
- Spring Boot Test
- Testcontainers

Infrastructure:
- Docker
- Docker Compose
- GitHub Actions

Use stable, compatible dependency versions.

---

# 3. SYSTEM ARCHITECTURE

Follow clean architecture and separation of concerns.

Backend modules:

1. benchmark
2. provider
3. evaluation
4. dataset
5. reporting
6. metrics
7. execution
8. configuration
9. common

Use appropriate design patterns:

- Strategy Pattern for review providers.
- Factory Pattern for provider creation.
- Adapter Pattern for external provider integrations.
- Repository Pattern for persistence.
- Builder Pattern where appropriate.
- Dependency Injection through Spring.

Define interfaces before implementing integrations.

Core interfaces:

CodeReviewProvider:
- getProviderName()
- review(CodeChange change)
- getCapabilities()

BenchmarkEvaluator:
- evaluate(ReviewResult result, GroundTruth groundTruth)

MetricCalculator:
- calculatePrecision()
- calculateRecall()
- calculateF1Score()
- calculateFalsePositiveRate()
- calculateFalseNegativeRate()

BenchmarkExecutor:
- executeBenchmark(BenchmarkConfiguration configuration)

All interfaces must have meaningful implementations.

---

# 4. CODE REVIEW PROVIDERS

Implement a pluggable provider architecture.

Initially implement:

1. MockReviewProvider
2. LocalStaticAnalysisProvider
3. ExternalProviderAdapter interface

MockReviewProvider must generate deterministic, configurable review findings for testing.

LocalStaticAnalysisProvider should support locally executable tools where practical, such as:
- Semgrep Community Edition
- Checkstyle
- SpotBugs

External integrations must be optional and configurable through environment variables.

Do not hardcode API keys.

Do not claim that a provider integration works unless it has actually been implemented and tested.

All provider failures must be captured and reported without crashing the entire benchmark.

---

# 5. BENCHMARK DATASET

Create a structured benchmark dataset containing realistic code changes.

Include examples of:

- Null pointer vulnerabilities
- SQL injection
- Broken authorization
- Insecure input validation
- Resource leaks
- Race conditions
- Incorrect exception handling
- Performance bottlenecks
- Memory leaks
- Incorrect business logic
- Missing edge-case handling
- Logging sensitive information
- Insecure deserialization

Each test case must contain:

- Unique ID
- Programming language
- Bug category
- Severity
- Description
- Original code
- Modified code
- Git diff
- Expected findings
- Ground-truth file path
- Relevant line numbers
- Explanation of the issue
- Expected remediation

Include both:
- Buggy code changes
- Clean code changes with no known defects

The clean examples are important for measuring false positives.

Start with at least 30 carefully designed benchmark cases.

Keep the dataset extensible so additional languages and test cases can be added without modifying core application logic.

Ground truth must be manually verified and version-controlled.

Do not generate fake benchmark results and present them as real provider performance.

---

# 6. BENCHMARK EXECUTION ENGINE

Implement an execution engine that:

1. Loads selected benchmark cases.
2. Retrieves the configured providers.
3. Sends identical code changes to every selected provider.
4. Records provider responses.
5. Measures execution time.
6. Handles timeouts.
7. Handles provider errors.
8. Normalizes findings into a common format.
9. Matches findings against ground truth.
10. Calculates evaluation metrics.
11. Persists benchmark results.
12. Generates a final comparison report.

Support:
- Single benchmark execution.
- Batch benchmark execution.
- Provider-specific execution.
- Category-specific execution.
- Repeated benchmark runs.
- Historical result comparison.

Make execution reproducible using a benchmark version, dataset version, provider configuration, and execution configuration.

Do not silently discard failed or timed-out provider runs.

---

# 7. EVALUATION METHODOLOGY

This is the most important part of the application.

Implement objective metrics.

Precision:

Precision = TP / (TP + FP)

Recall:

Recall = TP / (TP + FN)

F1 Score:

F1 = 2 × (Precision × Recall) / (Precision + Recall)

False Positive Rate:

FPR = FP / (FP + TN)

Where:

TP = Correctly identified defects.

FP = Reported defects that do not match verified ground truth.

FN = Genuine defects that the provider failed to identify.

TN = Correctly ignored negative opportunities.

IMPORTANT:

Do not simply compare review comment counts.

Implement finding normalization and matching.

Matching should consider:
- Bug category
- File path
- Line number proximity
- Finding description
- Severity
- Root cause

Use a configurable matching algorithm.

Support one-to-one matching so one provider finding cannot match multiple ground-truth defects.

Document matching limitations.

Do not calculate traditional TN or FPR unless the negative evaluation unit is clearly defined. Use clean benchmark cases and explicitly documented negative opportunities.

Additional metrics:

- Severity-weighted recall
- Critical issue detection rate
- Actionability score
- Duplicate finding rate
- Average review latency
- Provider failure rate
- Cost per review
- Cost per correctly detected issue

For actionability, use a documented rubric covering specificity, location accuracy, explanation, and remediation usefulness.

Clearly distinguish objectively measured metrics from human or model-based qualitative assessments.

---

# 8. FRONTEND DASHBOARD

Build a professional, modern engineering analytics dashboard.

Design requirements:
- Dark and light themes.
- Responsive layout.
- Clean typography.
- Consistent spacing.
- Professional developer-oriented UI.
- Interactive charts.
- Loading and error states.
- Empty states.
- Accessible components.

Pages:

A. Overview Dashboard

Display:
- Total benchmark runs
- Total providers evaluated
- Dataset size
- Average precision
- Average recall
- Average F1 score
- Provider failure rate

B. Provider Comparison

Show:
- Provider leaderboard
- Precision comparison
- Recall comparison
- F1 score comparison
- Review latency
- Cost per review
- Severity-weighted detection

C. Benchmark Explorer

Allow users to:
- Browse test cases
- Filter by language
- Filter by severity
- Filter by bug category
- View source code
- View expected findings
- View provider findings

D. Execution Center

Allow users to:
- Select benchmark datasets
- Select providers
- Configure execution
- Start a benchmark
- View execution progress
- View provider status
- Inspect errors

E. Detailed Reports

Show:
- Benchmark configuration
- Dataset version
- Provider versions
- Evaluation methodology
- Detected issues
- Missed issues
- False positives
- Execution time
- Metric breakdown

F. Historical Analytics

Compare benchmark runs over time.

G. Settings

Manage:
- Provider configuration
- API credentials
- Execution limits
- Benchmark settings

Never expose secrets in frontend responses.

---

# 9. DATABASE DESIGN

Create normalized database entities for:

- Provider
- ProviderConfiguration
- BenchmarkDataset
- BenchmarkCase
- GroundTruthFinding
- BenchmarkRun
- BenchmarkExecution
- ReviewFinding
- EvaluationResult
- BenchmarkReport

Use appropriate:
- Primary keys
- Foreign keys
- Indexes
- Unique constraints
- Timestamps
- Auditing fields

Use database migrations.

Do not store API secrets in plaintext.

---

# 10. REST API

Implement documented REST endpoints.

Examples:

GET /api/v1/providers

POST /api/v1/providers

GET /api/v1/benchmarks

POST /api/v1/benchmarks/run

GET /api/v1/benchmarks/{id}

GET /api/v1/benchmarks/{id}/results

GET /api/v1/benchmarks/{id}/comparison

GET /api/v1/datasets

GET /api/v1/datasets/{id}/cases

GET /api/v1/reports/{id}

GET /api/v1/analytics/overview

GET /api/v1/analytics/providers

Use:
- DTOs
- Request validation
- Consistent error responses
- Pagination
- Filtering
- Proper HTTP status codes
- OpenAPI/Swagger documentation

---

# 11. SECURITY

Implement security best practices:

- Validate all incoming data.
- Prevent command injection.
- Prevent path traversal.
- Restrict file access to benchmark workspace directories.
- Use timeouts for external processes.
- Sanitize untrusted provider output.
- Protect API credentials.
- Apply request size limits.
- Avoid logging sensitive information.
- Prevent unauthorized benchmark execution.
- Apply rate limiting where appropriate.

Treat submitted source code as untrusted input.

Never execute arbitrary submitted code directly on the host machine.

If executing code or static analysis tools, use isolated Docker containers with:
- No privileged mode
- Resource limits
- Execution timeouts
- Restricted filesystem access
- Network disabled by default
- Non-root execution

---

# 12. TESTING STRATEGY

Write meaningful automated tests.

Backend:
- Unit tests for metric calculations.
- Unit tests for finding matching.
- Provider adapter tests.
- Benchmark executor tests.
- Repository tests.
- REST API integration tests.
- Failure and timeout tests.

Frontend:
- Component tests.
- API integration tests.
- Dashboard rendering tests.
- Loading and error state tests.

Add edge cases:

- Zero findings.
- No ground-truth findings.
- Multiple findings for one defect.
- Duplicate provider findings.
- Incorrect line numbers.
- Provider timeout.
- Provider unavailable.
- Malformed provider response.
- Partial benchmark execution.

Ensure metric calculations handle division by zero safely.

---

# 13. REPORT GENERATION

Generate downloadable benchmark reports in JSON and CSV.

Include:
- Execution metadata
- Provider details
- Dataset details
- Metric results
- Individual findings
- False positives
- False negatives
- Execution errors

Reports must be reproducible and traceable to their original benchmark runs.

---

# 14. DOCUMENTATION

Create:

README.md
PROJECT_SPEC.md
ARCHITECTURE.md
BENCHMARK_METHODOLOGY.md
DATASET_GUIDE.md
API_DOCUMENTATION.md
CONTRIBUTING.md
SECURITY.md

README must explain:
- Problem statement
- Architecture
- Features
- Technology stack
- Local setup
- Docker setup
- How to add providers
- How to add benchmark cases
- How to execute benchmarks
- How to interpret results

BENCHMARK_METHODOLOGY.md must explain the evaluation formulas, finding matching, limitations, and reproducibility.

---

# 15. DEVELOPMENT AND DELIVERY RULES

Follow these rules strictly:

1. Do not generate the entire application in one uncontrolled code dump.
2. First inspect the repository.
3. Create the architecture and implementation plan.
4. Establish the folder structure.
5. Implement backend and frontend incrementally.
6. Compile and test after every major milestone.
7. Fix errors before moving forward.
8. Never leave placeholder implementations for core functionality.
9. Never fabricate benchmark results.
10. Use clean, maintainable, production-oriented code.
11. Follow SOLID principles.
12. Avoid unnecessary abstractions.
13. Add meaningful logging.
14. Keep configuration environment-driven.
15. Ensure the application can run locally with zero paid API usage.

---

# 16. REQUIRED INITIAL DELIVERY

Start by producing:

1. Architecture overview.
2. System component diagram.
3. Database ER diagram.
4. Complete repository folder structure.
5. API design.
6. Benchmark evaluation methodology.
7. Development roadmap.

Then implement Phase 1:

- Spring Boot backend initialization.
- React frontend initialization.
- PostgreSQL Docker configuration.
- Database entities and migrations.
- MockReviewProvider.
- LocalStaticAnalysisProvider interface and initial implementation.
- Benchmark dataset with at least 30 cases.
- Metric calculation engine.
- Finding matching engine.
- Initial dashboard.
- Automated tests.

After Phase 1 is working, proceed to additional functionality.

The final result must be a functioning, demonstrable benchmarking platform, not merely a prototype UI.

**Primary success criterion:**

A user must be able to run the same benchmark dataset against multiple review providers, objectively evaluate their findings against ground truth, and understand which provider performs better, where it fails, and why.

Build ReviewBench as if it were an open-source engineering evaluation tool that professional software teams could genuinely use.