package com.reviewbench.common.model;

import java.util.List;

/** Output of a provider call. Token and cost fields are null when the provider cannot report them. */
public record ReviewResult(
        List<Finding> findings,
        Long tokensIn,
        Long tokensOut,
        Double costUsd,
        String rawResponse) {

    public ReviewResult {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public static ReviewResult of(List<Finding> findings) {
        return new ReviewResult(findings, null, null, null, null);
    }
}
