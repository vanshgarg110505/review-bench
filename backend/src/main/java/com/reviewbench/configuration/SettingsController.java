package com.reviewbench.configuration;

import com.reviewbench.configuration.ProviderSettingsService.UpdateRequest;
import com.reviewbench.configuration.ProviderSettingsService.View;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Every endpoint here requires the API key, including reads. Credentials are write-only. */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Settings and credentials")
@RestController
@RequestMapping("/api/v1/settings")
@Validated
public class SettingsController {

    public record Limits(int maxParallelism, int defaultTimeoutSeconds, int maxTimeoutSeconds, int rateLimitPerMinute) {}

    public record SettingsView(boolean credentialStorageEnabled, Limits limits, List<View> providers) {}

    public record ProviderUpdate(Boolean enabled,
                                 @Size(min = 8, max = 512) @Pattern(regexp = "^[^\\p{Cntrl}]*$") String credential,
                                 boolean clearCredential) {}

    private final ProviderSettingsService service;
    private final ReviewBenchProperties props;
    private final CredentialRotationService rotation;

    public SettingsController(ProviderSettingsService service, ReviewBenchProperties props,
                              CredentialRotationService rotation) {
        this.service = service;
        this.props = props;
        this.rotation = rotation;
    }

    @PostMapping("/rotate-credentials")
    public CredentialRotationService.Result rotate() {
        return rotation.rotate();
    }

    @GetMapping
    public SettingsView get() {
        var ex = props.execution();
        return new SettingsView(service.credentialStorageEnabled(),
                new Limits(ex.maxParallelism(), ex.defaultTimeoutSeconds(), ex.maxTimeoutSeconds(), props.rateLimitPerMinute()),
                service.list());
    }

    @PutMapping("/providers/{key}")
    public View update(@PathVariable @Pattern(regexp = "[A-Za-z0-9._-]{1,64}") String key,
                       @Valid @RequestBody ProviderUpdate body, Authentication auth) {
        return service.update(key, new UpdateRequest(body.enabled(), body.credential(), body.clearCredential()),
                auth == null ? null : auth.getName());
    }
}
