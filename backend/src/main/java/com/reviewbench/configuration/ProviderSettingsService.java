package com.reviewbench.configuration;

import com.reviewbench.benchmark.entity.ProviderConfigurationEntity;
import com.reviewbench.benchmark.entity.ProviderEntity;
import com.reviewbench.benchmark.repository.ProviderConfigurationRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.common.error.NotFoundException;
import com.reviewbench.common.security.SecretCipher;
import com.reviewbench.provider.ExternalProviderAdapter;
import com.reviewbench.provider.ProviderFactory;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Per-provider settings. Every change inserts a new provider_configuration version (an audit trail); the
 * highest version wins. Credentials are encrypted before they touch the database and are never returned.
 */
@Service
public class ProviderSettingsService {

    public record UpdateRequest(Boolean enabled, String credential, boolean clearCredential) {}

    public record View(String key, String displayName, String kind, boolean synthetic, boolean enabled,
                       boolean usesCredential, boolean hasStoredCredential, boolean credentialFromEnvironment,
                       Boolean configured, int configVersion, Instant updatedAt) {}

    private final ProviderFactory factory;
    private final ProviderRepository providers;
    private final ProviderConfigurationRepository configs;
    private final SecretCipher cipher;
    private final CredentialStore credentials;

    public ProviderSettingsService(ProviderFactory factory, ProviderRepository providers,
                                   ProviderConfigurationRepository configs, SecretCipher cipher,
                                   CredentialStore credentials) {
        this.factory = factory;
        this.providers = providers;
        this.configs = configs;
        this.cipher = cipher;
        this.credentials = credentials;
    }

    public boolean credentialStorageEnabled() {
        return cipher.isEnabled();
    }

    @Transactional(readOnly = true)
    public List<View> list() {
        return factory.descriptors().stream().map(d -> view(d.key())).toList();
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(String key) {
        return providers.findByProviderKey(key)
                .flatMap(p -> configs.findFirstByProviderIdOrderByVersionDesc(p.getId()))
                .map(ProviderConfigurationEntity::isEnabled).orElse(true);
    }

    @Transactional
    public ProviderEntity ensureProvider(String key) {
        return providers.findByProviderKey(key).orElseGet(() -> {
            var d = factory.descriptor(key).orElseThrow(() -> new NotFoundException("Unknown provider: " + key));
            ProviderEntity p = new ProviderEntity();
            p.setProviderKey(key);
            p.setDisplayName(d.displayName());
            p.setKind(d.kind());
            p.setSynthetic(d.synthetic());
            return providers.save(p);
        });
    }

    @Transactional
    public View update(String key, UpdateRequest req, String by) {
        var descriptor = factory.descriptor(key).orElseThrow(() -> new NotFoundException("Unknown provider: " + key));
        if (req.clearCredential() && req.credential() != null) {
            throw new IllegalArgumentException("Send either credential or clearCredential, not both");
        }
        boolean touchesCredential = req.clearCredential() || req.credential() != null;
        if (touchesCredential && !descriptor.kind().equals("EXTERNAL")) {
            throw new IllegalArgumentException("Provider '" + key + "' does not use credentials");
        }
        if (req.credential() != null && !cipher.isEnabled()) {
            throw new IllegalStateException(
                    "Credential storage is disabled: set REVIEWBENCH_SECRET_KEY (base64, 32 bytes) on the server");
        }
        ProviderEntity provider = ensureProvider(key);
        var previous = configs.findFirstByProviderIdOrderByVersionDesc(provider.getId());

        ProviderConfigurationEntity next = new ProviderConfigurationEntity();
        next.setProviderId(provider.getId());
        next.setVersion(previous.map(p -> p.getVersion() + 1).orElse(1));
        next.setEnabled(req.enabled() != null ? req.enabled()
                : previous.map(ProviderConfigurationEntity::isEnabled).orElse(true));
        if (req.clearCredential()) {
            next.setEncryptedSecret(null);
        } else if (req.credential() != null) {
            next.setEncryptedSecret(cipher.encrypt(req.credential(), key));
        } else {
            next.setEncryptedSecret(previous.map(ProviderConfigurationEntity::getEncryptedSecret).orElse(null));
        }
        next.setCreatedBy(by);
        configs.save(next);
        return view(descriptor.key());
    }

    private View view(String key) {
        var d = factory.descriptor(key).orElseThrow();
        var cfg = providers.findByProviderKey(key)
                .flatMap(p -> configs.findFirstByProviderIdOrderByVersionDesc(p.getId()));
        boolean external = d.kind().equals("EXTERNAL");
        Boolean configured = factory.find(key).filter(p -> p instanceof ExternalProviderAdapter)
                .map(p -> ((ExternalProviderAdapter) p).isConfigured()).orElse(null);
        return new View(d.key(), d.displayName(), d.kind(), d.synthetic(),
                cfg.map(ProviderConfigurationEntity::isEnabled).orElse(true), external,
                cfg.map(c -> c.getEncryptedSecret() != null).orElse(false),
                external && credentials.fromEnvironment(key), configured,
                cfg.map(ProviderConfigurationEntity::getVersion).orElse(0),
                cfg.map(ProviderConfigurationEntity::getCreatedAt).orElse(null));
    }
}
