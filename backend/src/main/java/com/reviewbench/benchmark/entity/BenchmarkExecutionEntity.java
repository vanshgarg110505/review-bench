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
@Table(name = "benchmark_execution")
@Getter
@Setter
public class BenchmarkExecutionEntity extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "case_id", nullable = false)
    private Long caseId;

    @Column(name = "provider_id", nullable = false)
    private Long providerId;

    @Column(name = "provider_config_id")
    private Long providerConfigId;

    @Column(name = "repeat_index", nullable = false)
    private int repeatIndex;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "latency_ms", nullable = false)
    private long latencyMs;

    @Column(name = "tokens_in")
    private Long tokensIn;

    @Column(name = "tokens_out")
    private Long tokensOut;

    @Column(name = "cost_usd")
    private BigDecimal costUsd;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "raw_response")
    private String rawResponse;
}
