package com.reviewbench.common.model;

import java.util.Set;

public record ProviderCapabilities(
        Set<String> languages,
        boolean synthetic,
        boolean requiresNetwork,
        boolean requiresDocker,
        String version) {

    public ProviderCapabilities {
        languages = languages == null ? Set.of() : Set.copyOf(languages);
    }

    public boolean supports(String language) {
        return languages.isEmpty() || languages.contains(language.toLowerCase());
    }
}
