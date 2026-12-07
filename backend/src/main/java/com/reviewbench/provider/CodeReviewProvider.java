package com.reviewbench.provider;

import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ProviderCapabilities;
import com.reviewbench.common.model.ReviewResult;

/**
 * Strategy interface for a code review provider. Implementations may throw
 * {@link com.reviewbench.common.error.ProviderException}; the executor records the failure and continues.
 */
public interface CodeReviewProvider {

    String getProviderName();

    ReviewResult review(CodeChange change);

    ProviderCapabilities getCapabilities();
}
