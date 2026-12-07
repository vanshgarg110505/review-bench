package com.reviewbench;

import static org.assertj.core.api.Assertions.assertThat;

import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ProviderCapabilities;
import com.reviewbench.common.model.ReviewResult;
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

/** With no REVIEWBENCH_SECRET_KEY the server must refuse to store credentials rather than store them in plaintext. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "reviewbench.api-key=test-key-123",
        "reviewbench.secret-key=",
        "reviewbench.static-analysis.enabled=false"
})
@Testcontainers(disabledWithoutDocker = true)
class SettingsWithoutSecretKeyIntegrationTest {

    @TestConfiguration
    static class Config {
        @Bean
        ExternalProviderAdapter fakeExternal() {
            return new ExternalProviderAdapter() {
                public String getProviderName() {
                    return "fake-external";
                }

                public boolean isConfigured() {
                    return false;
                }

                public ReviewResult review(CodeChange change) {
                    return ReviewResult.of(List.of());
                }

                public ProviderCapabilities getCapabilities() {
                    return new ProviderCapabilities(Set.of(), false, true, false, "fake-1");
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
    @Autowired JdbcTemplate jdbc;

    @Test
    void credentialStorageIsRefusedAndNothingIsWritten() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-API-Key", "test-key-123");
        ResponseEntity<String> res = rest.exchange("http://localhost:" + port + "/api/v1/settings/providers/fake-external",
                HttpMethod.PUT, new HttpEntity<>("{\"credential\":\"sk-plaintext-should-not-land\"}", h), String.class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(res.getBody()).contains("REVIEWBENCH_SECRET_KEY").doesNotContain("sk-plaintext");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM provider_configuration WHERE encrypted_secret IS NOT NULL",
                Integer.class)).isZero();

        ResponseEntity<String> view = rest.exchange("http://localhost:" + port + "/api/v1/settings", HttpMethod.GET,
                new HttpEntity<>(h), String.class);
        assertThat(view.getBody()).contains("\"credentialStorageEnabled\":false");
    }
}
