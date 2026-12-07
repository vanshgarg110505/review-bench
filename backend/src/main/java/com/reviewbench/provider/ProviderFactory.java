package com.reviewbench.provider;

import com.reviewbench.common.model.GroundTruth;
import com.reviewbench.configuration.ReviewBenchProperties;
import com.reviewbench.dataset.BenchmarkCaseDefinition;
import com.reviewbench.dataset.DatasetService;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Builds the configured providers once at startup and exposes them through {@link ProviderRegistry}.
 * Mock profiles replay seeded scenarios derived from ground truth and are always marked synthetic;
 * they exist to exercise the pipeline and say nothing about real tools. No external vendor adapter
 * ships yet, so none is registered.
 */
@Component
public class ProviderFactory implements ProviderRegistry {

    private static final Logger log = LoggerFactory.getLogger(ProviderFactory.class);

    public record Descriptor(String key, String displayName, String kind, boolean synthetic, String version) {}

    private final Map<String, CodeReviewProvider> providers = new LinkedHashMap<>();
    private final Map<String, Descriptor> descriptors = new LinkedHashMap<>();

    public ProviderFactory(ReviewBenchProperties props, DatasetService datasetService,
                           org.springframework.beans.factory.ObjectProvider<ExternalProviderAdapter> adapters) {
        if (props.mock().enabled()) {
            List<GroundTruth> truths = datasetService.dataset().cases().stream()
                    .map(BenchmarkCaseDefinition::toGroundTruth).toList();
            long seed = props.mock().seed();
            registerMock("mock-thorough", "Mock: thorough (synthetic)", truths, 0.90, 0.20, seed, 5);
            registerMock("mock-balanced", "Mock: balanced (synthetic)", truths, 0.60, 0.40, seed + 1, 5);
            registerMock("mock-noisy", "Mock: noisy (synthetic)", truths, 0.80, 1.00, seed + 2, 5);
            registerMock("mock-silent", "Mock: silent (synthetic)", truths, 0.00, 0.00, seed + 3, 0);
        }
        var sa = props.staticAnalysis();
        if (sa.enabled()) {
            var settings = new LocalStaticAnalysisProvider.Settings(sa.dockerBinary(), sa.image(), sa.rules(),
                    props.workspace(), Duration.ofSeconds(sa.timeoutSeconds()), sa.memory(), sa.cpus());
            register(new LocalStaticAnalysisProvider(settings, new ProcessRunner.Default()), "LOCAL_STATIC",
                    "Semgrep (local, Docker sandbox)");
        }
        var jt = props.javaTools();
        if (jt.checkstyleEnabled()) {
            register(new CheckstyleProvider(javaToolSettings(props, jt.checkstyleImage()), new ProcessRunner.Default()),
                    "LOCAL_STATIC", "Checkstyle (local, Docker sandbox)");
        }
        if (jt.spotbugsEnabled()) {
            register(new SpotBugsProvider(javaToolSettings(props, jt.spotbugsImage()), new ProcessRunner.Default()),
                    "LOCAL_STATIC", "SpotBugs + FindSecBugs (local, Docker sandbox)");
        }
        adapters.orderedStream().forEach(a -> register(a, "EXTERNAL", a.getProviderName()));
        log.info("Registered providers: {}", providers.keySet());
    }

    private static SandboxedJavaTool.Settings javaToolSettings(ReviewBenchProperties props, String image) {
        var jt = props.javaTools();
        return new SandboxedJavaTool.Settings(props.staticAnalysis().dockerBinary(), image, props.workspace(),
                Duration.ofSeconds(jt.timeoutSeconds()), jt.memory(), jt.cpus());
    }

    private void registerMock(String name, String display, List<GroundTruth> truths, double recall, double noise,
                              long seed, long latencyMs) {
        var scenario = MockScenario.fromGroundTruth(name, truths, recall, noise, seed, latencyMs);
        register(new MockReviewProvider(name, scenario), "MOCK", display);
    }

    private void register(CodeReviewProvider p, String kind, String display) {
        providers.put(p.getProviderName(), p);
        var caps = p.getCapabilities();
        descriptors.put(p.getProviderName(),
                new Descriptor(p.getProviderName(), display, kind, caps.synthetic(), caps.version()));
    }

    @Override
    public Optional<CodeReviewProvider> find(String name) {
        return Optional.ofNullable(providers.get(name));
    }

    @Override
    public List<String> names() {
        return List.copyOf(providers.keySet());
    }

    public List<Descriptor> descriptors() {
        return List.copyOf(descriptors.values());
    }

    public Optional<Descriptor> descriptor(String key) {
        return Optional.ofNullable(descriptors.get(key));
    }
}
