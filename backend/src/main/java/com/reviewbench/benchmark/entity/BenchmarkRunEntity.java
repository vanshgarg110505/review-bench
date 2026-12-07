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
@Table(name = "benchmark_run")
@Getter
@Setter
public class BenchmarkRunEntity extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "dataset_id", nullable = false)
    private Long datasetId;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "config_json", nullable = false)
    private String configJson;

    @Column(name = "config_hash", nullable = false)
    private String configHash;

    @Column(name = "dataset_hash", nullable = false)
    private String datasetHash;

    @Column(name = "app_version", nullable = false)
    private String appVersion;

    @Column(name = "total_executions", nullable = false)
    private int totalExecutions;

    @Column(name = "completed_executions", nullable = false)
    private int completedExecutions;

    @Column(name = "warnings_json", nullable = false)
    private String warningsJson = "[]";

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
