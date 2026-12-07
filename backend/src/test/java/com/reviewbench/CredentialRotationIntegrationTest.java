package com.reviewbench;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ProviderCapabilities;
import com.reviewbench.common.model.ReviewResult;
import com.reviewbench.configuration.CredentialRotationService;
import com.reviewbench.configuration.CredentialStore;
import com.reviewbench.provider.ExternalProviderAdapter;
import java.util.Base64;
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

/**
 * Phase 1 (this class's context, key B current + key A previous) simulates an operator who just swapped keys: a
 * credential written earlier under key A (inserted below in the legacy v1 and the v2 formats) must still resolve, and
 * the rotate endpoint must re-encrypt everything under B without changing what resolves.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "reviewbench.api-key=test-key-123",
        "reviewbench.secret-key=" + CredentialRotationIntegrationTest.KEY_B,
        "reviewbench.secret-key-previous=" + CredentialRotationIntegrationTest.KEY_A,
        "reviewbench.static-analysis.enabled=false"
})
@Testcontainers(disabledWithoutDocker = true)
class CredentialRotationIntegrationTest {

    static final String KEY_A = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";
    static final String KEY_B = "AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=";

    @TestConfiguration
    static class Config {
        @Bean
        ExternalProviderAdapter rotating() {
            return new ExternalProviderAdapter() {
                public String getProviderName() {
                    return "rotating-ext";
                }

                public boolean isConfigured() {
                    return true;
                }

                public ReviewResult review(CodeChange change) {
                    return ReviewResult.of(List.of());
                }

                public ProviderCapabilities getCapabilities() {
                    return new ProviderCapabilities(Set.of(), false, true, false, "r-1");
                }
            };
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
    @Autowired CredentialRotationService rotation;

    private ResponseEntity<String> call(HttpMethod m, String path, String body, boolean key) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (key) {
            h.set("X-API-Key", "test-key-123");
        }
        return rest.exchange("http://localhost:" + port + path, m, new HttpEntity<>(body, h), String.class);
    }

    private static String encryptWith(String base64Key, String plaintext, String context) {
        return new com.reviewbench.common.security.SecretCipher(base64Key).encrypt(plaintext, context);
    }

    private static String legacyV1(String base64Key, String plaintext, String context) throws Exception {
        byte[] raw = Base64.getDecoder().decode(base64Key);
        byte[] iv = new byte[12];
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(raw, "AES"),
                new javax.crypto.spec.GCMParameterSpec(128, iv));
        c.updateAAD(context.getBytes());
        byte[] ct = c.doFinal(plaintext.getBytes());
        byte[] all = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(ct, 0, all, iv.length, ct.length);
        return "v1:" + Base64.getEncoder().encodeToString(all);
    }

    @Test
    void rotationRequiresTheApiKey() {
        assertThat(call(HttpMethod.POST, "/api/v1/settings/rotate-credentials", null, false).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void oldKeyCredentialsKeepWorkingAndRotationMovesThemToTheCurrentKey() throws Exception {
        call(HttpMethod.PUT, "/api/v1/settings/providers/rotating-ext", "{\"enabled\":true}", true);
        Long providerId = jdbc.queryForObject("SELECT id FROM provider WHERE provider_key = 'rotating-ext'", Long.class);

        // Two historical versions written under the old key: one legacy v1, one v2. A third already uses the new key.
        jdbc.update("INSERT INTO provider_configuration (provider_id, version, settings_json, encrypted_secret, enabled) VALUES (?, 10, '{}', ?, true)",
                providerId, legacyV1(KEY_A, "secret-v10", "rotating-ext"));
        jdbc.update("INSERT INTO provider_configuration (provider_id, version, settings_json, encrypted_secret, enabled) VALUES (?, 11, '{}', ?, true)",
                providerId, encryptWith(KEY_A, "secret-v11", "rotating-ext"));
        jdbc.update("INSERT INTO provider_configuration (provider_id, version, settings_json, encrypted_secret, enabled) VALUES (?, 12, '{}', ?, true)",
                providerId, encryptWith(KEY_A, "latest-secret", "rotating-ext"));

        assertThat(store.resolve("rotating-ext")).as("latest version resolves through the previous key").contains("latest-secret");

        ResponseEntity<String> res = call(HttpMethod.POST, "/api/v1/settings/rotate-credentials", null, true);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = mapper.readTree(res.getBody());
        assertThat(body.get("rotated").asInt()).isEqualTo(3);
        assertThat(body.get("total").asInt()).isEqualTo(3);
        assertThat(body.get("currentKeyId").asText()).hasSize(8);
        assertThat(res.getBody()).doesNotContain("latest-secret").doesNotContain("secret-v1");

        List<String> stored = jdbc.queryForList("SELECT encrypted_secret FROM provider_configuration WHERE provider_id = ? AND encrypted_secret IS NOT NULL",
                String.class, providerId);
        assertThat(stored).hasSize(3).allSatisfy(s -> assertThat(s).startsWith("v2:" + body.get("currentKeyId").asText() + ":"));

        // Everything is now readable with ONLY the new key, and the secret did not change.
        var onlyNew = new com.reviewbench.common.security.SecretCipher(KEY_B);
        String latest = jdbc.queryForObject("SELECT encrypted_secret FROM provider_configuration WHERE provider_id = ? AND version = 12",
                String.class, providerId);
        assertThat(onlyNew.decrypt(latest, "rotating-ext")).isEqualTo("latest-secret");
        assertThat(store.resolve("rotating-ext")).contains("latest-secret");

        // Idempotent: a second rotation has nothing left to do.
        JsonNode again = mapper.readTree(call(HttpMethod.POST, "/api/v1/settings/rotate-credentials", null, true).getBody());
        assertThat(again.get("rotated").asInt()).isZero();
        assertThat(again.get("alreadyCurrent").asInt()).isEqualTo(3);
    }

    @Test
    void anUndecryptableValueAbortsTheWholeRotationAndChangesNothing() throws Exception {
        call(HttpMethod.PUT, "/api/v1/settings/providers/rotating-ext", "{\"enabled\":true}", true);
        Long providerId = jdbc.queryForObject("SELECT id FROM provider WHERE provider_key = 'rotating-ext'", Long.class);
        String unknownKey = "AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=";
        String good = encryptWith(KEY_A, "good-secret", "rotating-ext");
        String orphan = encryptWith(unknownKey, "orphan", "rotating-ext");
        jdbc.update("INSERT INTO provider_configuration (provider_id, version, settings_json, encrypted_secret, enabled) VALUES (?, 20, '{}', ?, true)", providerId, good);
        jdbc.update("INSERT INTO provider_configuration (provider_id, version, settings_json, encrypted_secret, enabled) VALUES (?, 21, '{}', ?, true)", providerId, orphan);

        ResponseEntity<String> res = call(HttpMethod.POST, "/api/v1/settings/rotate-credentials", null, true);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(res.getBody()).doesNotContain("good-secret").doesNotContain("orphan\"");

        assertThat(jdbc.queryForObject("SELECT encrypted_secret FROM provider_configuration WHERE provider_id = ? AND version = 20",
                String.class, providerId)).as("transaction rolled back").isEqualTo(good);
        jdbc.update("DELETE FROM provider_configuration WHERE provider_id = ? AND version IN (20, 21)", providerId);
    }
}
