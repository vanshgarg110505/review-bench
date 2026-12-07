package com.reviewbench.configuration;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "reviewbench")
public record ReviewBenchProperties(
        String datasetPath,
        String workspacePath,
        String apiKey,
        String secretKey,
        String secretKeyPrevious,
        String corsAllowedOrigins,
        int rateLimitPerMinute,
        Execution execution,
        StaticAnalysis staticAnalysis,
        JavaTools javaTools,
        Mock mock,
        Llm llm) {

    public Path dataset() {
        return Path.of(datasetPath).toAbsolutePath().normalize();
    }

    public Path workspace() {
        return Path.of(workspacePath).toAbsolutePath().normalize();
    }

    public record Execution(int maxParallelism, int defaultTimeoutSeconds, int maxTimeoutSeconds) {}

    public record StaticAnalysis(boolean enabled, String dockerBinary, String image, String rulesPath,
                                 int timeoutSeconds, String memory, String cpus) {

        public Path rules() {
            return Path.of(rulesPath).toAbsolutePath().normalize();
        }
    }

    public record Mock(boolean enabled, long seed) {}

    /** Sandboxed Java analyzers; each needs its image built locally and is off by default. */
    public record JavaTools(boolean checkstyleEnabled, String checkstyleImage, boolean spotbugsEnabled,
                            String spotbugsImage, int timeoutSeconds, String memory, String cpus) {}

    /** OpenAI-compatible chat-completions provider. Registered only when baseUrl is set. */
    public record Llm(String name, String baseUrl, String model, boolean requireKey, boolean jsonMode,
                      int timeoutSeconds, int maxCodeChars, Double priceInPer1k, Double priceOutPer1k) {}
}
