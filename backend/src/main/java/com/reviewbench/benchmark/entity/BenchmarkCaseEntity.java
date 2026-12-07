package com.reviewbench.benchmark.entity;

import com.reviewbench.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "benchmark_case")
@Getter
@Setter
public class BenchmarkCaseEntity extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "dataset_id", nullable = false)
    private Long datasetId;

    @Column(name = "case_key", nullable = false)
    private String caseKey;

    @Column(name = "language", nullable = false)
    private String language;

    @Column(name = "category", nullable = false)
    private String category;

    @Column(name = "severity", nullable = false)
    private String severity;

    @Column(name = "clean", nullable = false)
    private boolean clean;

    @Column(name = "description", nullable = false)
    private String description;

    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "original_code", nullable = false)
    private String originalCode;

    @Column(name = "modified_code", nullable = false)
    private String modifiedCode;

    @Column(name = "git_diff", nullable = false)
    private String gitDiff;

    @Column(name = "explanation")
    private String explanation;

    @Column(name = "remediation")
    private String remediation;

    @Column(name = "verified_by")
    private String verifiedBy;

    @Column(name = "verified_at")
    private String verifiedAt;
}
