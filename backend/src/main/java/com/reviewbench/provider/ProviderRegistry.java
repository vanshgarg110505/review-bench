package com.reviewbench.provider;

import java.util.List;
import java.util.Optional;

/** Lookup of configured providers by name. Backed by {@link ProviderFactory} in the running app. */
public interface ProviderRegistry {

    Optional<CodeReviewProvider> find(String name);

    List<String> names();
}
