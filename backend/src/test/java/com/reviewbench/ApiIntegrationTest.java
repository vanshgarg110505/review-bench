package com.reviewbench;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "reviewbench.api-key=test-key-123",
        "reviewbench.static-analysis.enabled=false",
        "reviewbench.rate-limit-per-minute=1000",
        "reviewbench.dataset-path=../dataset"
})
@Testcontainers(disabledWithoutDocker = true)
class ApiIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;
    @Autowired ObjectMapper mapper;

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    private HttpHeaders json(boolean withKey) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (withKey) {
            h.set("X-API-Key", "test-key-123");
        }
        return h;
    }

    private JsonNode get(String path) throws Exception {
        ResponseEntity<String> r = rest.getForEntity(url(path), String.class);
        assertThat(r.getStatusCode()).as(path).isEqualTo(HttpStatus.OK);
        return mapper.readTree(r.getBody());
    }

    private ResponseEntity<String> post(String path, String body, boolean withKey) {
        return rest.exchange(url(path), HttpMethod.POST, new HttpEntity<>(body, json(withKey)), String.class);
    }

    @Test
    void readEndpointsArePublicAndExposeDatasetAndProviders() throws Exception {
        JsonNode providers = get("/api/v1/providers");
        assertThat(providers).extracting(n -> n.get("key").asText())
                .contains("mock-thorough", "mock-silent").doesNotContain("local-semgrep");
        providers.forEach(p -> assertThat(p.get("synthetic").asBoolean()).isTrue());

        JsonNode datasets = get("/api/v1/datasets");
        assertThat(datasets).hasSize(1);
        long datasetId = datasets.get(0).get("id").asLong();
        assertThat(datasets.get(0).get("caseCount").asInt()).isGreaterThanOrEqualTo(30);

        JsonNode page = get("/api/v1/datasets/" + datasetId + "/cases?size=5&language=java");
        assertThat(page.get("items")).hasSizeLessThanOrEqualTo(5);
        page.get("items").forEach(c -> assertThat(c.get("language").asText()).isEqualTo("java"));
        assertThat(page.get("totalItems").asInt()).isPositive();

        String first = page.get("items").get(0).get("id").asText();
        JsonNode detail = get("/api/v1/datasets/" + datasetId + "/cases/" + first);
        assertThat(detail.get("modifiedCode").asText()).isNotBlank();

        assertThat(rest.getForEntity(url("/api/v1/datasets/999999/cases"), String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(rest.getForEntity(url("/api/v1/benchmarks/999999"), String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void startingARunRequiresTheApiKey() {
        String body = "{\"providers\":[\"mock-thorough\"]}";
        assertThat(post("/api/v1/benchmarks/run", body, false).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        HttpHeaders wrong = json(false);
        wrong.set("X-API-Key", "nope");
        assertThat(rest.exchange(url("/api/v1/benchmarks/run"), HttpMethod.POST, new HttpEntity<>(body, wrong),
                String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void invalidRunRequestsAreRejectedWithConsistentErrors() throws Exception {
        for (String bad : new String[] {
                "{}", "{\"providers\":[]}", "{\"providers\":[\"mock-thorough\"],\"repeats\":999}",
                "{\"providers\":[\"../etc/passwd\"]}", "{\"providers\":[\"mock-thorough\"],\"timeoutSeconds\":0}",
                "not json"}) {
            ResponseEntity<String> r = post("/api/v1/benchmarks/run", bad, true);
            assertThat(r.getStatusCode()).as(bad).isEqualTo(HttpStatus.BAD_REQUEST);
            JsonNode err = mapper.readTree(r.getBody());
            assertThat(err.get("status").asInt()).isEqualTo(400);
            assertThat(err.has("message")).isTrue();
        }
        ResponseEntity<String> unknown = post("/api/v1/benchmarks/run", "{\"providers\":[\"ghost\"]}", true);
        assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(unknown.getBody()).contains("ghost").doesNotContain("Exception");
    }

    @Test
    void endToEndRunProducesPersistedMetricsAndComparison() throws Exception {
        ResponseEntity<String> created = post("/api/v1/benchmarks/run",
                "{\"providers\":[\"mock-thorough\",\"mock-balanced\",\"mock-noisy\",\"mock-silent\"],\"repeats\":1,\"timeoutSeconds\":30}",
                true);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long runId = mapper.readTree(created.getBody()).get("id").asLong();

        JsonNode run = awaitCompletion(runId);
        assertThat(run.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(run.get("synthetic").asBoolean()).isTrue();
        assertThat(run.get("datasetHash").asText()).hasSize(64);
        assertThat(run.get("configHash").asText()).hasSize(64);

        JsonNode comparison = get("/api/v1/benchmarks/" + runId + "/comparison");
        assertThat(comparison.get("containsSyntheticProviders").asBoolean()).isTrue();
        assertThat(comparison.get("note").asText()).contains("SYNTHETIC");
        JsonNode board = comparison.get("leaderboard");
        assertThat(board).hasSize(4);

        JsonNode thorough = byProvider(board, "mock-thorough");
        JsonNode silent = byProvider(board, "mock-silent");
        JsonNode noisy = byProvider(board, "mock-noisy");
        assertThat(thorough.get("recall").asDouble()).isGreaterThan(0.7);
        assertThat(thorough.get("precision").asDouble()).isGreaterThan(0.5);
        assertThat(silent.get("recall").asDouble()).isZero();
        assertThat(silent.get("precision").isNull()).as("precision undefined with no findings").isTrue();
        assertThat(silent.get("falsePositiveRate").asDouble()).isZero();
        assertThat(noisy.get("falsePositiveRate").asDouble()).isGreaterThan(thorough.get("falsePositiveRate").asDouble());
        assertThat(board.get(0).get("provider").asText()).isEqualTo("mock-thorough");

        JsonNode category = get("/api/v1/benchmarks/" + runId + "/results?scope=CATEGORY");
        assertThat(category).isNotEmpty();
        category.forEach(m -> assertThat(m.get("scope").asText()).isEqualTo("CATEGORY"));

        JsonNode execs = get("/api/v1/benchmarks/" + runId + "/executions?provider=mock-thorough&size=100");
        assertThat(execs.get("totalItems").asInt()).isEqualTo(run.get("totalExecutions").asInt() / 4);
        assertThat(execs.get("items").findValuesAsText("outcome")).isNotEmpty();

        JsonNode overview = get("/api/v1/analytics/overview");
        assertThat(overview.get("completedRuns").asInt()).isPositive();
        assertThat(overview.get("includesSynthetic").asBoolean()).isTrue();

        JsonNode list = get("/api/v1/benchmarks?size=5");
        assertThat(list.get("items")).isNotEmpty();
    }

    @Test
    void reportsAreStoredTraceableAndExportableAsJsonAndCsv() throws Exception {
        ResponseEntity<String> created = post("/api/v1/benchmarks/run",
                "{\"providers\":[\"mock-thorough\",\"mock-silent\"]}", true);
        long runId = mapper.readTree(created.getBody()).get("id").asLong();
        JsonNode run = awaitCompletion(runId);

        ResponseEntity<String> res = rest.getForEntity(url("/api/v1/reports/" + runId), String.class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        String checksum = res.getHeaders().getFirst("X-Report-Checksum");
        assertThat(checksum).hasSize(64);
        JsonNode report = mapper.readTree(res.getBody());
        assertThat(report.get("run").get("id").asLong()).isEqualTo(runId);
        assertThat(report.get("run").get("configHash").asText()).isEqualTo(run.get("configHash").asText());
        assertThat(report.get("dataset").get("contentHash").asText()).isEqualTo(run.get("datasetHash").asText());
        assertThat(report.get("containsSyntheticProviders").asBoolean()).isTrue();
        assertThat(report.get("notes").get(0).asText()).contains("SYNTHETIC");
        assertThat(report.get("providers")).hasSize(2);
        assertThat(report.get("executions")).hasSize(run.get("totalExecutions").asInt());

        long silentMisses = 0;
        for (JsonNode m : report.get("falseNegatives")) {
            if (m.get("provider").asText().equals("mock-silent")) {
                silentMisses++;
                assertThat(m.get("reason").asText()).isEqualTo("NOT_DETECTED");
            }
        }
        assertThat(silentMisses).as("silent provider misses every expected finding").isEqualTo(28);
        report.get("falsePositives").forEach(fp ->
                assertThat(fp.get("finding").get("outcome").asText()).isEqualTo("FALSE_POSITIVE"));

        // The stored report is immutable: fetching again returns the identical bytes and checksum.
        ResponseEntity<String> again = rest.getForEntity(url("/api/v1/reports/" + runId), String.class);
        assertThat(again.getBody()).isEqualTo(res.getBody());
        assertThat(again.getHeaders().getFirst("X-Report-Checksum")).isEqualTo(checksum);

        ResponseEntity<String> csv = rest.getForEntity(url("/api/v1/reports/" + runId + "/findings.csv"), String.class);
        assertThat(csv.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(csv.getHeaders().getContentType().toString()).startsWith("text/csv");
        assertThat(csv.getHeaders().getFirst("Content-Disposition")).contains("attachment");
        String[] lines = csv.getBody().split("\r\n");
        assertThat(lines[0]).startsWith("run_id,dataset,dataset_version,provider,synthetic");
        assertThat(csv.getBody()).contains("FALSE_NEGATIVE").contains("TRUE_POSITIVE");

        ResponseEntity<String> metrics = rest.getForEntity(url("/api/v1/reports/" + runId + "/metrics.csv"), String.class);
        assertThat(metrics.getBody().split("\r\n")[0]).contains("precision,recall,f1");
        assertThat(metrics.getBody()).contains("mock-thorough").contains("OVERALL");

        assertThat(rest.getForEntity(url("/api/v1/reports/999999"), String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void historyAndDiffComparesRunsAndWarnsWhenNotLikeForLike() throws Exception {
        long a = completedRun("{\"providers\":[\"mock-thorough\",\"mock-silent\"]}");
        long b = completedRun("{\"providers\":[\"mock-thorough\",\"mock-silent\"]}");
        long c = completedRun("{\"providers\":[\"mock-thorough\"],\"categories\":[\"SQL_INJECTION\"]}");

        JsonNode same = get("/api/v1/benchmarks/compare?base=" + a + "&other=" + b);
        assertThat(same.get("comparable").asBoolean()).isTrue();
        assertThat(same.get("warnings")).isEmpty();
        JsonNode thorough = byProvider(same.get("providers"), "mock-thorough");
        assertThat(thorough.get("f1Delta").asDouble()).isZero();
        JsonNode silent = byProvider(same.get("providers"), "mock-silent");
        assertThat(silent.get("precision").isNull()).isTrue();
        assertThat(silent.get("precisionDelta").isNull()).as("undefined precision must not become a numeric delta").isTrue();

        JsonNode diff = get("/api/v1/benchmarks/compare?base=" + a + "&other=" + c);
        assertThat(diff.get("comparable").asBoolean()).isFalse();
        assertThat(diff.get("warnings").toString()).contains("execution configurations").contains("mock-silent");
        JsonNode onlyBase = byProvider(diff.get("providers"), "mock-silent");
        assertThat(onlyBase.get("inBase").asBoolean()).isTrue();
        assertThat(onlyBase.get("inOther").asBoolean()).isFalse();
        assertThat(onlyBase.get("f1Delta").isNull()).isTrue();

        assertThat(rest.getForEntity(url("/api/v1/benchmarks/compare?base=" + a + "&other=" + a), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.getForEntity(url("/api/v1/benchmarks/compare?base=" + a + "&other=999999"), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(rest.getForEntity(url("/api/v1/benchmarks/compare?base=" + a), String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        JsonNode history = get("/api/v1/analytics/history?provider=mock-thorough");
        assertThat(history.get("points")).hasSizeGreaterThanOrEqualTo(3);
        history.get("points").forEach(p -> assertThat(p.get("provider").asText()).isEqualTo("mock-thorough"));
        assertThat(history.get("mixedDatasets").asBoolean()).isFalse();
        assertThat(history.get("warnings").toString()).contains("execution configurations");
        long[] ids = new long[history.get("points").size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = history.get("points").get(i).get("runId").asLong();
        }
        assertThat(ids).isSorted();

        assertThat(rest.getForEntity(url("/api/v1/analytics/history?provider=../x"), String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.getForEntity(url("/api/v1/analytics/history?limit=0"), String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void repeatsProduceVarianceAndActionabilityIsReportedSeparately() throws Exception {
        long id = completedRun("{\"providers\":[\"mock-thorough\",\"mock-noisy\"],\"repeats\":3}");
        JsonNode run = get("/api/v1/benchmarks/" + id);
        assertThat(run.get("totalExecutions").asInt()).isEqualTo(2 * 36 * 3);

        JsonNode variance = get("/api/v1/benchmarks/" + id + "/variance");
        assertThat(variance).hasSize(2);
        for (JsonNode v : variance) {
            assertThat(v.get("repeats").asInt()).isEqualTo(3);
            assertThat(v.get("synthetic").asBoolean()).isTrue();
            assertThat(v.get("note").asText()).contains("deterministic");
            JsonNode f1 = v.get("f1");
            assertThat(f1.get("n").asInt()).isEqualTo(3);
            assertThat(f1.get("stdDev").asDouble()).as("deterministic mock: identical repeats").isZero();
            assertThat(f1.get("min").asDouble()).isEqualTo(f1.get("max").asDouble());
        }

        JsonNode results = get("/api/v1/benchmarks/" + id + "/results?scope=REPEAT");
        assertThat(results).hasSize(6);

        JsonNode overall = get("/api/v1/benchmarks/" + id + "/results?scope=OVERALL");
        for (JsonNode m : overall) {
            assertThat(m.get("actionabilityHeuristic").isNull()).isFalse();
            assertThat(m.get("actionabilityHeuristic").asDouble()).isBetween(0.0, 1.0);
            assertThat(m.get("actionabilityTruePositives").asDouble()).isBetween(0.0, 1.0);
        }

        long single = completedRun("{\"providers\":[\"mock-thorough\"],\"categories\":[\"SQL_INJECTION\"]}");
        assertThat(get("/api/v1/benchmarks/" + single + "/variance")).as("no repeats, no variance rows").isEmpty();
        assertThat(rest.getForEntity(url("/api/v1/benchmarks/999999/variance"), String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    private ResponseEntity<String> put(String path, String body, boolean withKey) {
        return rest.exchange(url(path), HttpMethod.PUT, new HttpEntity<>(body, json(withKey)), String.class);
    }

    @Test
    void humanRatingsAreSeparateQualitativeAndRequireTheKeyToWrite() throws Exception {
        long id = completedRun("{\"providers\":[\"mock-thorough\"],\"categories\":[\"SQL_INJECTION\"]}");

        JsonNode queue = get("/api/v1/benchmarks/" + id + "/rating-queue?size=5");
        assertThat(queue.get("items")).isNotEmpty();
        long findingId = queue.get("items").get(0).get("findingId").asLong();
        assertThat(queue.get("items").get(0).get("ratings")).isEmpty();

        String ok = "{\"reviewer\":\"Priya N\",\"specificity\":3,\"location\":2,\"explanation\":1,\"remediation\":3,\"notes\":\"clear fix\"}";
        assertThat(put("/api/v1/findings/" + findingId + "/rating", ok, false).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(put("/api/v1/findings/" + findingId + "/rating", ok, true).getStatusCode()).isEqualTo(HttpStatus.OK);

        // A second reviewer, and an update by the first (upsert, not a duplicate).
        put("/api/v1/findings/" + findingId + "/rating", ok.replace("Priya N", "Sam").replace("\"specificity\":3", "\"specificity\":1"), true);
        put("/api/v1/findings/" + findingId + "/rating", ok.replace("\"location\":2", "\"location\":3"), true);

        JsonNode after = get("/api/v1/benchmarks/" + id + "/rating-queue?size=5");
        JsonNode rated = after.get("items").get(0).get("ratings");
        assertThat(rated).hasSize(2);
        assertThat(get("/api/v1/benchmarks/" + id + "/rating-queue?unratedOnly=true&size=100").get("totalItems").asInt())
                .isEqualTo(after.get("totalItems").asInt() - 1);

        JsonNode summary = get("/api/v1/benchmarks/" + id + "/human-ratings");
        assertThat(summary.get("note").asText()).contains("QUALITATIVE");
        JsonNode p = summary.get("providers").get(0);
        assertThat(p.get("provider").asText()).isEqualTo("mock-thorough");
        assertThat(p.get("synthetic").asBoolean()).isTrue();
        assertThat(p.get("findingsRated").asInt()).isEqualTo(1);
        assertThat(p.get("ratings").asInt()).isEqualTo(2);
        assertThat(p.get("reviewers").asInt()).isEqualTo(2);
        assertThat(p.get("findingsWithMultipleReviewers").asInt()).isEqualTo(1);
        // Priya (after her update): 3,3,1,3   Sam: 1,2,1,3   -> means over 3: specificity 2/3, location 5/6, explanation 1/3
        assertThat(p.get("specificity").asDouble()).isCloseTo(2.0 / 3, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(p.get("location").asDouble()).isCloseTo(5.0 / 6, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(p.get("explanation").asDouble()).isCloseTo(1.0 / 3, org.assertj.core.data.Offset.offset(1e-9));

        // Never leaks into the objective metrics.
        JsonNode metrics = get("/api/v1/benchmarks/" + id + "/results?scope=OVERALL").get(0);
        assertThat(metrics.toString()).doesNotContain("human").doesNotContain("Priya");
        assertThat(metrics.get("actionabilityHeuristic").asDouble()).isBetween(0.0, 1.0);
    }

    @Test
    void invalidHumanRatingsAreRejected() throws Exception {
        long id = completedRun("{\"providers\":[\"mock-thorough\"],\"categories\":[\"SQL_INJECTION\"]}");
        long findingId = get("/api/v1/benchmarks/" + id + "/rating-queue?size=1").get("items").get(0).get("findingId").asLong();
        String base = "\"specificity\":1,\"location\":1,\"explanation\":1,\"remediation\":1";
        for (String bad : new String[] {
                "{\"reviewer\":\"\"," + base + "}", "{" + base + "}",
                "{\"reviewer\":\"A\",\"specificity\":4,\"location\":1,\"explanation\":1,\"remediation\":1}",
                "{\"reviewer\":\"A\",\"specificity\":-1,\"location\":1,\"explanation\":1,\"remediation\":1}",
                "{\"reviewer\":\"<script>\"," + base + "}"}) {
            assertThat(put("/api/v1/findings/" + findingId + "/rating", bad, true).getStatusCode()).as(bad).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(put("/api/v1/findings/999999/rating", "{\"reviewer\":\"A\"," + base + "}", true).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(rest.getForEntity(url("/api/v1/benchmarks/999999/rating-queue"), String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void openApiDocumentAndSwaggerUiAreServed() throws Exception {
        ResponseEntity<String> docs = rest.getForEntity(url("/v3/api-docs"), String.class);
        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode spec = mapper.readTree(docs.getBody());
        assertThat(spec.get("openapi").asText()).startsWith("3.");
        assertThat(spec.get("paths").has("/api/v1/benchmarks/run")).isTrue();
        assertThat(spec.get("paths").has("/api/v1/providers")).isTrue();
        assertThat(spec.get("paths").has("/api/v1/reports/{runId}")).isTrue();

        assertThat(spec.at("/components/securitySchemes/ApiKey/name").asText()).isEqualTo("X-API-Key");
        assertThat(spec.at("/components/securitySchemes/ApiKey/in").asText()).isEqualTo("header");
        assertThat(spec.at("/info/title").asText()).isEqualTo("ReviewBench API");
        java.util.Set<String> tags = new java.util.HashSet<>();
        spec.get("paths").forEach(p -> p.forEach(op -> op.path("tags").forEach(tg -> tags.add(tg.asText()))));
        assertThat(tags).contains("Reports", "Human ratings (qualitative)", "Settings and credentials",
                "History and run comparison", "Benchmarks, datasets and providers");

        ResponseEntity<String> ui = rest.getForEntity(url("/swagger-ui/index.html"), String.class);
        assertThat(ui.getStatusCode()).isEqualTo(HttpStatus.OK);
        String csp = ui.getHeaders().getFirst("Content-Security-Policy");
        assertThat(csp).as("Swagger UI needs its own scripts and styles; a blanket default-src 'none' renders it blank")
                .doesNotContain("default-src 'none'");
        // The API itself keeps the strict policy.
        assertThat(rest.getForEntity(url("/api/v1/providers"), String.class).getHeaders().getFirst("Content-Security-Policy"))
                .contains("default-src 'none'");
    }

    @Test
    void providerAggregatesSummariseAcrossRunsAndKeepUndefinedUndefined() throws Exception {
        completedRun("{\"providers\":[\"mock-thorough\",\"mock-silent\"]}");
        completedRun("{\"providers\":[\"mock-thorough\"],\"categories\":[\"SQL_INJECTION\"]}");

        JsonNode all = get("/api/v1/analytics/providers");
        JsonNode thorough = byProvider(all, "mock-thorough");
        assertThat(thorough.get("completedRuns").asInt()).isGreaterThanOrEqualTo(2);
        assertThat(thorough.get("synthetic").asBoolean()).isTrue();
        assertThat(thorough.get("meanF1").asDouble()).isBetween(0.0, 1.0);
        assertThat(thorough.get("bestF1").asDouble()).isGreaterThanOrEqualTo(thorough.get("worstF1").asDouble());
        assertThat(thorough.get("note").asText()).contains("Synthetic").contains("differ");

        JsonNode silent = byProvider(all, "mock-silent");
        assertThat(silent.get("meanPrecision").isNull()).as("silent never reports a finding: precision stays undefined").isTrue();
        assertThat(silent.get("meanRecall").asDouble()).isZero();
    }

    private long completedRun(String body) throws Exception {
        long id = mapper.readTree(post("/api/v1/benchmarks/run", body, true).getBody()).get("id").asLong();
        assertThat(awaitCompletion(id).get("status").asText()).isEqualTo("COMPLETED");
        return id;
    }

    @Test
    void filteredRunOnlyExecutesSelectedCategory() throws Exception {
        ResponseEntity<String> created = post("/api/v1/benchmarks/run",
                "{\"providers\":[\"mock-thorough\"],\"categories\":[\"SQL_INJECTION\"]}", true);
        long runId = mapper.readTree(created.getBody()).get("id").asLong();
        JsonNode run = awaitCompletion(runId);
        assertThat(run.get("totalExecutions").asInt()).isEqualTo(3);

        ResponseEntity<String> none = post("/api/v1/benchmarks/run",
                "{\"providers\":[\"mock-thorough\"],\"languages\":[\"cobol\"]}", true);
        assertThat(none.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void errorResponsesDoNotLeakInternals() {
        ResponseEntity<String> r = rest.getForEntity(url("/api/v1/benchmarks/not-a-number"), String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(r.getBody()).doesNotContain("at com.", "java.lang");
    }

    private JsonNode awaitCompletion(long runId) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (System.nanoTime() < deadline) {
            JsonNode run = get("/api/v1/benchmarks/" + runId);
            String status = run.get("status").asText();
            if (status.equals("COMPLETED") || status.equals("FAILED")) {
                return run;
            }
            Thread.sleep(250);
        }
        throw new AssertionError("Run " + runId + " did not finish in time");
    }

    private static JsonNode byProvider(JsonNode board, String key) {
        for (JsonNode n : board) {
            if (n.get("provider").asText().equals(key)) {
                return n;
            }
        }
        throw new AssertionError("provider missing from board: " + key);
    }
}
