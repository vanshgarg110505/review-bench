package com.reviewbench.common.model;

/** The unit of work sent identically to every provider. Never contains ground truth. */
public record CodeChange(
        String caseKey,
        String language,
        String filePath,
        String originalCode,
        String modifiedCode,
        String diff) {
}
