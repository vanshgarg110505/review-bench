package com.reviewbench.configuration;

import com.reviewbench.benchmark.entity.ProviderConfigurationEntity;
import com.reviewbench.benchmark.repository.ProviderConfigurationRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.common.security.SecretCipher;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of provider credentials, for adapters. An environment variable
 * {@code REVIEWBENCH_PROVIDER_<KEY>_API_KEY} (key upper-cased, non-alphanumerics as '_') wins over a stored credential.
 * Plaintext only ever exists in memory, in the caller.
 */
@Component
public class CredentialStore {

    private final ProviderRepository providers;
    private final ProviderConfigurationRepository configs;
    private final SecretCipher cipher;

    public CredentialStore(ProviderRepository providers, ProviderConfigurationRepository configs, SecretCipher cipher) {
        this.providers = providers;
        this.configs = configs;
        this.cipher = cipher;
    }

    public static String envVarName(String providerKey) {
        return "REVIEWBENCH_PROVIDER_" + providerKey.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_") + "_API_KEY";
    }

    @Transactional(readOnly = true)
    public Optional<String> resolve(String providerKey) {
        String env = System.getenv(envVarName(providerKey));
        if (env != null && !env.isBlank()) {
            return Optional.of(env);
        }
        if (!cipher.isEnabled()) {
            return Optional.empty();
        }
        return providers.findByProviderKey(providerKey)
                .flatMap(p -> configs.findFirstByProviderIdOrderByVersionDesc(p.getId()))
                .map(ProviderConfigurationEntity::getEncryptedSecret)
                .map(s -> cipher.decrypt(s, providerKey));
    }

    public boolean fromEnvironment(String providerKey) {
        String env = System.getenv(envVarName(providerKey));
        return env != null && !env.isBlank();
    }
}
