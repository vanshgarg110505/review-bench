package com.reviewbench.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reviewbench.common.error.ProviderException;
import com.reviewbench.common.error.ProviderException.Kind;
import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.common.model.Severity;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Talks to an in-process HTTP server that imitates the chat-completions protocol. It does NOT test any real vendor. */
class OpenAiCompatibleProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final CodeChange CHANGE = new CodeChange("RB-1", "java", "src/A.java", "old\n",
            "line one\nline two\nline three\n", "@@ diff @@");

    private HttpServer server;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String reply = "";
    private volatile long delayMs = 0;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            lastBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            lastAuth.set(ex.getRequestHeaders().getFirst("Authorization"));
            lastPath.set(ex.getRequestURI().getPath());
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] out = reply.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    private OpenAiCompatibleProvider provider(Optional<String> key, boolean requireKey, Duration timeout) {
        var s = new OpenAiCompatibleProvider.Settings("llm-test", base(), "test-model", requireKey, true, timeout, 10_000,
                0.001, 0.002);
        return new OpenAiCompatibleProvider(s, () -> key, OpenAiCompatibleProvider.defaultClient());
    }

    private OpenAiCompatibleProvider provider() {
        return provider(Optional.of("sk-test-secret-key"), true, Duration.ofSeconds(5));
    }

    private static String completion(String content) throws IOException {
        var root = MAPPER.createObjectNode();
        root.putArray("choices").addObject().putObject("message").put("role", "assistant").put("content", content);
        root.putObject("usage").put("prompt_tokens", 1000).put("completion_tokens", 500);
        return MAPPER.writeValueAsString(root);
    }

    @Test
    void sendsOnlyTheChangeWithNumberedLinesAndTheKeyInTheAuthHeader() throws Exception {
        reply = completion("{\"findings\":[]}");
        ReviewResult r = provider().review(CHANGE);

        assertThat(r.findings()).isEmpty();
        assertThat(lastPath.get()).isEqualTo("/v1/chat/completions");
        assertThat(lastAuth.get()).isEqualTo("Bearer sk-test-secret-key");
        JsonNode req = MAPPER.readTree(lastBody.get());
        assertThat(req.get("model").asText()).isEqualTo("test-model");
        assertThat(req.get("temperature").asInt()).isZero();
        assertThat(req.get("response_format").get("type").asText()).isEqualTo("json_object");
        String user = req.get("messages").get(1).get("content").asText();
        assertThat(user).contains("File: src/A.java").contains("1: line one").contains("3: line three").contains("@@ diff @@");
        assertThat(lastBody.get()).doesNotContain("sk-test-secret-key");
        assertThat(req.get("messages").get(0).get("content").asText()).contains("untrusted DATA");
    }

    @Test
    void parsesFindingsNormalizesFieldsAndComputesCostFromReportedTokens() throws Exception {
        reply = completion("""
                {"findings":[
                  {"line_start":2,"line_end":3,"category":"sql_injection","severity":"critical","message":"Query built from input","root_cause":"concatenation","suggestion":"Use a prepared statement"},
                  {"line_start":1,"category":"made-up-category","severity":"weird","message":"Something else"}
                ]}""");
        ReviewResult r = provider().review(CHANGE);

        assertThat(r.findings()).hasSize(2);
        var f = r.findings().get(0);
        assertThat(f.filePath()).isEqualTo("src/A.java");
        assertThat(f.lineStart()).isEqualTo(2);
        assertThat(f.lineEnd()).isEqualTo(3);
        assertThat(f.category()).isEqualTo(BugCategory.SQL_INJECTION);
        assertThat(f.severity()).isEqualTo(Severity.CRITICAL);
        var g = r.findings().get(1);
        assertThat(g.lineEnd()).isEqualTo(1);
        assertThat(g.category()).isEqualTo(BugCategory.OTHER);
        assertThat(g.severity()).isEqualTo(Severity.MEDIUM);
        assertThat(r.tokensIn()).isEqualTo(1000);
        assertThat(r.tokensOut()).isEqualTo(500);
        assertThat(r.costUsd()).isCloseTo(1000 / 1000.0 * 0.001 + 500 / 1000.0 * 0.002, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void acceptsJsonWrappedInMarkdownFences() throws Exception {
        reply = completion("```json\n{\"findings\":[{\"line_start\":1,\"message\":\"m\"}]}\n```");
        assertThat(provider().review(CHANGE).findings()).hasSize(1);
    }

    @Test
    void costIsAbsentWithoutPricesOrUsage() throws Exception {
        var noPrice = new OpenAiCompatibleProvider(new OpenAiCompatibleProvider.Settings("n", base(), "m", false, true,
                Duration.ofSeconds(5), 10_000, null, null), Optional::empty, OpenAiCompatibleProvider.defaultClient());
        reply = completion("{\"findings\":[]}");
        assertThat(noPrice.review(CHANGE).costUsd()).isNull();
    }

    @Test
    void authAndNotFoundAreUnavailableOtherHttpErrorsAreErrors() {
        status = 401;
        reply = "{\"error\":{\"message\":\"Incorrect API key provided: sk-test-secret-key\"}}";
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOfSatisfying(ProviderException.class, e -> {
            assertThat(e.kind()).isEqualTo(Kind.UNAVAILABLE);
            assertThat(e.getMessage()).contains("401");
            assertThat(e.getMessage()).as("error text is persisted and shown in reports").doesNotContain("sk-test-secret-key");
        });
        status = 404;
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.UNAVAILABLE));
        status = 429;
        reply = "{\"error\":{\"message\":\"Rate limit for key sk-test-secret-key exceeded\"}}";
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOfSatisfying(ProviderException.class, e -> {
            assertThat(e.kind()).isEqualTo(Kind.ERROR);
            assertThat(e.getMessage()).contains("Rate limit").contains("[redacted]").doesNotContain("sk-test-secret-key");
        });
        status = 500;
        reply = "<html>oops</html>";
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.ERROR));
    }

    @Test
    void malformedOutputIsMalformedNeverPartiallyAccepted() throws Exception {
        for (String bad : new String[] {
                "not json at all",
                "{\"findings\":\"nope\"}",
                "{}",
                "{\"findings\":[{\"line_start\":0,\"message\":\"m\"}]}",
                "{\"findings\":[{\"line_start\":5,\"line_end\":2,\"message\":\"m\"}]}",
                "{\"findings\":[{\"message\":\"no line\"}]}",
                "{\"findings\":[{\"line_start\":1,\"message\":\"\"}]}",
                "{\"findings\":[{\"line_start\":1,\"message\":\"ok\"},{\"line_start\":\"x\",\"message\":\"bad second\"}]}",
                "[1,2,3]"}) {
            reply = completion(bad);
            assertThatThrownBy(() -> provider().review(CHANGE)).as(bad).isInstanceOfSatisfying(ProviderException.class,
                    e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED));
        }
        reply = "{\"choices\":[]}";
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED));
        reply = "garbage";
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED));
    }

    @Test
    void hostileTextIsSanitizedAndCapped() throws Exception {
        String huge = "A".repeat(5000);
        reply = completion("{\"findings\":[{\"line_start\":1,\"message\":\"" + huge + "\\u001b[31mred\\u0007\"}]}");
        var f = provider().review(CHANGE).findings().get(0);
        assertThat(f.message()).hasSizeLessThanOrEqualTo(1000).doesNotContain("\u001b").doesNotContain("\u0007");
    }

    @Test
    void tooManyFindingsIsMalformed() throws Exception {
        StringBuilder sb = new StringBuilder("{\"findings\":[");
        for (int i = 0; i < 101; i++) {
            sb.append(i > 0 ? "," : "").append("{\"line_start\":1,\"message\":\"m\"}");
        }
        reply = completion(sb.append("]}").toString());
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED));
    }

    @Test
    void slowServerTimesOutAsAnError() throws Exception {
        reply = completion("{\"findings\":[]}");
        delayMs = 1500;
        var p = provider(Optional.of("sk-test-secret-key"), true, Duration.ofMillis(300));
        assertThatThrownBy(() -> p.review(CHANGE)).isInstanceOfSatisfying(ProviderException.class, e -> {
            assertThat(e.kind()).isEqualTo(Kind.ERROR);
            assertThat(e.getMessage()).containsIgnoringCase("timed out");
        });
    }

    @Test
    void unreachableServerIsUnavailable() {
        server.stop(0);
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.UNAVAILABLE));
    }

    @Test
    void missingKeyWhenRequiredMeansNotConfiguredAndNoRequestIsSent() {
        var p = provider(Optional.empty(), true, Duration.ofSeconds(5));
        assertThat(p.isConfigured()).isFalse();
        assertThatThrownBy(() -> p.review(CHANGE)).isInstanceOfSatisfying(ProviderException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.UNAVAILABLE));
        assertThat(lastBody.get()).as("no request must have been sent").isNull();

        var local = provider(Optional.empty(), false, Duration.ofSeconds(5));
        assertThat(local.isConfigured()).isTrue();
        assertThat(lastAuth.get()).isNull();
    }

    @Test
    void oversizedChangeIsRejectedBeforeAnythingIsSent() {
        var big = new CodeChange("RB-2", "java", "src/B.java", "", "x".repeat(20_000), "d");
        assertThatThrownBy(() -> provider().review(big)).isInstanceOf(ProviderException.class)
                .hasMessageContaining("larger than");
        assertThat(lastBody.get()).isNull();
    }

    @Test
    void redirectsAreNotFollowed() {
        status = 302;
        reply = "";
        assertThatThrownBy(() -> provider().review(CHANGE)).isInstanceOf(ProviderException.class);
    }

    @Test
    void groundTruthShapedDataCannotAppearInTheRequest() throws Exception {
        reply = completion("{\"findings\":[]}");
        provider().review(CHANGE);
        String body = lastBody.get();
        assertThat(body).doesNotContain("expectedFindings").doesNotContain("explanation").doesNotContain("remediation");
    }
}
