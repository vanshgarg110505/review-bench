package com.reviewbench;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ProviderCapabilities;
import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.configuration.CredentialStore;
import com.reviewbench.provider.ExternalProviderAdapter;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "reviewbench.api-key=test-key-123",
        // 32 bytes of 0x2a, base64
        "reviewbench.secret-key=KioqKioqKioqKioqKioqKioqKioqKioqKioqKioqKio=",
        "reviewbench.static-analysis.enabled=false",
        "reviewbench.rate-limit-per-minute=1000"
})
@Testcontainers(disabledWithoutDocker = true)
class SettingsIntegrationTest {

    static class FakeExternal implements ExternalProviderAdapter {
        private final CredentialStore credentials;

        FakeExternal(CredentialStore credentials) {
            this.credentials = credentials;
        }

        public String getProviderName() {
            return "fake-external";
        }

        public boolean isConfigured() {
            return credentials.resolve("fake-external").isPresent();
        }

        public ReviewResult review(CodeChange change) {
            return ReviewResult.of(List.of());
        }

        public ProviderCapabilities getCapabilities() {
            return new ProviderCapabilities(Set.of(), false, true, false, "fake-1");
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        ExternalProviderAdapter fakeExternal(CredentialStore credentials) {
            return new FakeExternal(credentials);
        }
    }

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
    @Autowired JdbcTemplate jdbc;
    @Autowired CredentialStore store;

    private static final String SECRET = "sk-super-secret-value-9876";

    private String url(String p) {
        return "http://localhost:" + port + p;
    }

    private ResponseEntity<String> call(HttpMethod m, String path, String body, boolean key) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (key) {
            h.set("X-API-Key", "test-key-123");
        }
        return rest.exchange(url(path), m, new HttpEntity<>(body, h), String.class);
    }

    @Test
    void settingsRequireTheApiKeyEvenForReads() {
        assertThat(call(HttpMethod.GET, "/api/v1/settings", null, false).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(call(HttpMethod.PUT, "/api/v1/settings/providers/fake-external", "{\"enabled\":false}", false)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(call(HttpMethod.GET, "/api/v1/settings", null, true).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void credentialIsEncryptedAtRestResolvableAndNeverReturned() throws Exception {
        ResponseEntity<String> before = call(HttpMethod.GET, "/api/v1/settings", null, true);
        JsonNode view = mapper.readTree(before.getBody());
        assertThat(view.get("credentialStorageEnabled").asBoolean()).isTrue();
        JsonNode fake = byKey(view.get("providers"), "fake-external");
        assertThat(fake.get("usesCredential").asBoolean()).isTrue();
        assertThat(fake.get("configured").asBoolean()).isFalse();

        ResponseEntity<String> put = call(HttpMethod.PUT, "/api/v1/settings/providers/fake-external",
                "{\"credential\":\"" + SECRET + "\"}", true);
        assertThat(put.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(put.getBody()).doesNotContain(SECRET);
        JsonNode updated = mapper.readTree(put.getBody());
        assertThat(updated.get("hasStoredCredential").asBoolean()).isTrue();
        assertThat(updated.get("configured").asBoolean()).isTrue();
        assertThat(updated.get("configVersion").asInt()).isPositive();

        assertThat(call(HttpMethod.GET, "/api/v1/settings", null, true).getBody()).doesNotContain(SECRET);

        String stored = jdbc.queryForObject("""
                SELECT c.encrypted_secret FROM provider_configuration c JOIN provider p ON p.id = c.provider_id
                WHERE p.provider_key = 'fake-external' ORDER BY c.version DESC LIMIT 1""", String.class);
        assertThat(stored).startsWith("v2:").doesNotContain(SECRET);
        assertThat(store.resolve("fake-external")).contains(SECRET);

        ResponseEntity<String> cleared = call(HttpMethod.PUT, "/api/v1/settings/providers/fake-external",
                "{\"clearCredential\":true}", true);
        assertThat(mapper.readTree(cleared.getBody()).get("hasStoredCredential").asBoolean()).isFalse();
        assertThat(store.resolve("fake-external")).isEmpty();

        Integer versions = jdbc.queryForObject("""
                SELECT count(*) FROM provider_configuration c JOIN provider p ON p.id = c.provider_id
                WHERE p.provider_key = 'fake-external'""", Integer.class);
        assertThat(versions).as("every change is a new audited version").isGreaterThanOrEqualTo(2);
    }

    @Test
    void validationRejectsBadInput() {
        for (String body : new String[] {"{\"credential\":\"short\"}", "{\"credential\":\"abcdefgh\\u0007ijk\"}",
                "{\"credential\":\"abcdefghijk\",\"clearCredential\":true}"}) {
            assertThat(call(HttpMethod.PUT, "/api/v1/settings/providers/fake-external", body, true).getStatusCode())
                    .as(body).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(call(HttpMethod.PUT, "/api/v1/settings/providers/ghost", "{\"enabled\":true}", true).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        ResponseEntity<String> mock = call(HttpMethod.PUT, "/api/v1/settings/providers/mock-thorough",
                "{\"credential\":\"abcdefghijk\"}", true);
        assertThat(mock.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(mock.getBody()).contains("does not use credentials");
    }

    @Test
    void disabledProviderCannotBeRunAndCanBeReEnabled() {
        String run = "{\"providers\":[\"mock-silent\"],\"categories\":[\"SQL_INJECTION\"]}";
        assertThat(call(HttpMethod.PUT, "/api/v1/settings/providers/mock-silent", "{\"enabled\":false}", true)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<String> blocked = call(HttpMethod.POST, "/api/v1/benchmarks/run", run, true);
        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(blocked.getBody()).contains("disabled");

        call(HttpMethod.PUT, "/api/v1/settings/providers/mock-silent", "{\"enabled\":true}", true);
        assertThat(call(HttpMethod.POST, "/api/v1/benchmarks/run", run, true).getStatusCode())
                .isEqualTo(HttpStatus.ACCEPTED);
    }

    private static JsonNode byKey(JsonNode arr, String key) {
        for (JsonNode n : arr) {
            if (n.get("key").asText().equals(key)) {
                return n;
            }
        }
        throw new AssertionError("missing " + key);
    }
}
