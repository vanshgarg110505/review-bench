package com.reviewbench.configuration;

import com.reviewbench.provider.ExternalProviderAdapter;
import com.reviewbench.provider.OpenAiCompatibleProvider;
import java.net.URI;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registers the OpenAI-compatible provider only when an operator sets a base URL. */
@Configuration
public class LlmProviderConfig {

    @Bean
    ExternalProviderAdapter openAiCompatibleProvider(ReviewBenchProperties props, CredentialStore credentials) {
        var llm = props.llm();
        if (llm == null || llm.baseUrl() == null || llm.baseUrl().isBlank()) {
            return null;
        }
        URI uri = URI.create(llm.baseUrl());
        if (!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme())) {
            throw new IllegalStateException("REVIEWBENCH_LLM_BASE_URL must be an http(s) URL");
        }
        if (llm.requireKey() && "http".equals(uri.getScheme()) && !isLoopback(uri.getHost())) {
            throw new IllegalStateException(
                    "REVIEWBENCH_LLM_BASE_URL uses plain http for a non-local host while an API key is required; use https");
        }
        var settings = new OpenAiCompatibleProvider.Settings(llm.name(), llm.baseUrl(), llm.model(), llm.requireKey(),
                llm.jsonMode(), Duration.ofSeconds(llm.timeoutSeconds()), llm.maxCodeChars(), llm.priceInPer1k(),
                llm.priceOutPer1k());
        return new OpenAiCompatibleProvider(settings, () -> credentials.resolve(llm.name()),
                OpenAiCompatibleProvider.defaultClient());
    }

    private static boolean isLoopback(String host) {
        return host != null && (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1")
                || host.equals("[::1]") || host.equals("host.docker.internal"));
    }
}
