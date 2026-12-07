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
@Table(name = "benchmark_report")
@Getter
@Setter
public class BenchmarkReportEntity extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, unique = true)
    private Long runId;

    @Column(name = "format_version", nullable = false)
    private String formatVersion;

    @Column(name = "json_payload", nullable = false)
    private String jsonPayload;

    @Column(name = "checksum", nullable = false)
    private String checksum;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt = Instant.now();
}
