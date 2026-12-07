package com.reviewbench;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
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

/** Whole app + real PostgreSQL + an in-process fake OpenAI-compatible server. Proves wiring, not any real vendor. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "reviewbench.api-key=test-key-123",
        "reviewbench.secret-key=KioqKioqKioqKioqKioqKioqKioqKioqKioqKioqKio=",
        "reviewbench.static-analysis.enabled=false",
        "reviewbench.rate-limit-per-minute=1000",
        "reviewbench.llm.name=llm-fake",
        "reviewbench.llm.model=fake-model",
        "reviewbench.llm.require-key=true",
        "reviewbench.llm.price-in-per1k=0.01",
        "reviewbench.llm.price-out-per1k=0.02"
})
@Testcontainers(disabledWithoutDocker = true)
class LlmProviderIntegrationTest {

    static final List<String> authHeaders = new CopyOnWriteArrayList<>();
    static final HttpServer FAKE;

    static {
        try {
            FAKE = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            FAKE.createContext("/", ex -> {
                authHeaders.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
                ex.getRequestBody().readAllBytes();
                if (!"Bearer sk-integration-key-123".equals(ex.getRequestHeaders().getFirst("Authorization"))) {
                    byte[] err = "{\"error\":{\"message\":\"bad key\"}}".getBytes(StandardCharsets.UTF_8);
                    ex.sendResponseHeaders(401, err.length);
                    ex.getResponseBody().write(err);
                    ex.close();
                    return;
                }
                String content = "{\\\"findings\\\":[]}";
                byte[] out = ("{\"choices\":[{\"message\":{\"content\":\"" + content
                        + "\"}}],\"usage\":{\"prompt_tokens\":2000,\"completion_tokens\":100}}").getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(200, out.length);
                ex.getResponseBody().write(out);
                ex.close();
            });
            FAKE.start();
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @AfterAll
    static void stopFake() {
        FAKE.stop(0);
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("reviewbench.llm.base-url", () -> "http://127.0.0.1:" + FAKE.getAddress().getPort() + "/v1");
    }

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;
    @Autowired ObjectMapper mapper;

    private ResponseEntity<String> call(HttpMethod m, String path, String body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-API-Key", "test-key-123");
        return rest.exchange("http://localhost:" + port + path, m, new HttpEntity<>(body, h), String.class);
    }

    private JsonNode awaitRun(long id) throws Exception {
        long end = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (System.nanoTime() < end) {
            JsonNode run = mapper.readTree(call(HttpMethod.GET, "/api/v1/benchmarks/" + id, null).getBody());
            if (run.get("status").asText().equals("COMPLETED") || run.get("status").asText().equals("FAILED")) {
                return run;
            }
            Thread.sleep(250);
        }
        throw new AssertionError("run did not finish");
    }

    @Test
    void adapterIsRegisteredUnconfiguredThenRunsNonSyntheticOnceACredentialIsStored() throws Exception {
        JsonNode providers = mapper.readTree(call(HttpMethod.GET, "/api/v1/providers", null).getBody());
        JsonNode llm = null;
        for (JsonNode p : providers) {
            if (p.get("key").asText().equals("llm-fake")) {
                llm = p;
            }
        }
        assertThat(llm).as("llm-fake is registered").isNotNull();
        assertThat(llm.get("kind").asText()).isEqualTo("EXTERNAL");
        assertThat(llm.get("synthetic").asBoolean()).isFalse();

        // No credential yet: the run completes, every execution is UNAVAILABLE, and nothing was sent to the server.
        long first = mapper.readTree(call(HttpMethod.POST, "/api/v1/benchmarks/run",
                "{\"providers\":[\"llm-fake\"],\"categories\":[\"SQL_INJECTION\"]}").getBody()).get("id").asLong();
        assertThat(awaitRun(first).get("status").asText()).isEqualTo("COMPLETED");
        JsonNode metrics = mapper.readTree(call(HttpMethod.GET, "/api/v1/benchmarks/" + first + "/results?scope=OVERALL", null).getBody());
        assertThat(metrics.get(0).get("failureRate").asDouble()).isEqualTo(1.0);
        assertThat(metrics.get(0).get("fn").asInt()).isPositive();
        assertThat(authHeaders).isEmpty();

        // Store a credential through the encrypted settings path.
        ResponseEntity<String> put = call(HttpMethod.PUT, "/api/v1/settings/providers/llm-fake",
                "{\"credential\":\"sk-integration-key-123\"}");
        assertThat(put.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(put.getBody()).doesNotContain("sk-integration-key-123");
        assertThat(mapper.readTree(put.getBody()).get("configured").asBoolean()).isTrue();

        long second = mapper.readTree(call(HttpMethod.POST, "/api/v1/benchmarks/run",
                "{\"providers\":[\"llm-fake\"],\"categories\":[\"SQL_INJECTION\"]}").getBody()).get("id").asLong();
        JsonNode run = awaitRun(second);
        assertThat(run.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(run.get("synthetic").asBoolean()).isFalse();
        assertThat(authHeaders).isNotEmpty().allMatch(h -> h.equals("Bearer sk-integration-key-123"));

        JsonNode overall = mapper.readTree(call(HttpMethod.GET, "/api/v1/benchmarks/" + second + "/results?scope=OVERALL", null).getBody()).get(0);
        assertThat(overall.get("synthetic").asBoolean()).isFalse();
        assertThat(overall.get("failureRate").asDouble()).isZero();
        assertThat(overall.get("recall").asDouble()).as("fake model reports nothing").isZero();
        // 2000 in * 0.01/1k + 100 out * 0.02/1k = 0.022 per review.
        assertThat(overall.get("costPerReview").asDouble()).isCloseTo(0.022, org.assertj.core.data.Offset.offset(1e-6));

        String report = call(HttpMethod.GET, "/api/v1/reports/" + second, null).getBody();
        assertThat(report).doesNotContain("sk-integration-key-123").contains("\"containsSyntheticProviders\" : false");
    }
}
