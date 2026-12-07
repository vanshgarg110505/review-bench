package com.reviewbench.common.model;

import java.util.List;

/** Verified expected findings for one case. An empty list means the case is clean. */
public record GroundTruth(String caseKey, List<Finding> findings) {

    public GroundTruth {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public boolean isClean() {
        return findings.isEmpty();
    }
}
