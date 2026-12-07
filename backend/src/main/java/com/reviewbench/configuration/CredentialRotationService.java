package com.reviewbench.configuration;

import com.reviewbench.benchmark.entity.ProviderConfigurationEntity;
import com.reviewbench.benchmark.entity.ProviderEntity;
import com.reviewbench.benchmark.repository.ProviderConfigurationRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.common.security.SecretCipher;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Re-encrypts every stored credential (all configuration versions, so history stays decryptable) with the current key.
 * It runs in one transaction: if any value cannot be decrypted, nothing is changed. Plaintext exists only in memory
 * during the call and is never logged. This is key maintenance, not a configuration change, so versions are not added.
 */
@Service
public class CredentialRotationService {

    public record Result(String currentKeyId, int total, int rotated, int alreadyCurrent) {}

    private static final Logger log = LoggerFactory.getLogger(CredentialRotationService.class);

    private final ProviderConfigurationRepository configs;
    private final ProviderRepository providers;
    private final SecretCipher cipher;

    public CredentialRotationService(ProviderConfigurationRepository configs, ProviderRepository providers,
                                     SecretCipher cipher) {
        this.configs = configs;
        this.providers = providers;
        this.cipher = cipher;
    }

    @Transactional
    public Result rotate() {
        if (!cipher.isEnabled()) {
            throw new IllegalStateException(
                    "Credential storage is disabled: set REVIEWBENCH_SECRET_KEY (base64, 32 bytes) on the server");
        }
        Map<Long, String> keyByProviderId = providers.findAll().stream()
                .collect(Collectors.toMap(ProviderEntity::getId, ProviderEntity::getProviderKey));
        List<ProviderConfigurationEntity> withSecret = configs.findAll().stream()
                .filter(c -> c.getEncryptedSecret() != null).toList();

        int rotated = 0;
        for (ProviderConfigurationEntity c : withSecret) {
            if (!cipher.needsRotation(c.getEncryptedSecret())) {
                continue;
            }
            String context = keyByProviderId.get(c.getProviderId());
            String plaintext = cipher.decrypt(c.getEncryptedSecret(), context);
            c.setEncryptedSecret(cipher.encrypt(plaintext, context));
            configs.save(c);
            rotated++;
        }
        log.info("Credential rotation: {} of {} stored credentials re-encrypted with key {}", rotated, withSecret.size(),
                cipher.currentKeyId());
        return new Result(cipher.currentKeyId(), withSecret.size(), rotated, withSecret.size() - rotated);
    }
}
