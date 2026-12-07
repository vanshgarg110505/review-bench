package com.reviewbench.provider;

/**
 * Adapter contract for third-party review services. Credentials come from environment-driven
 * configuration only; an adapter that is not configured reports so and is never executed.
 * No vendor adapter ships yet, so none is claimed to work.
 */
public interface ExternalProviderAdapter extends CodeReviewProvider {

    /** True when every required credential/endpoint setting is present. */
    boolean isConfigured();
}
