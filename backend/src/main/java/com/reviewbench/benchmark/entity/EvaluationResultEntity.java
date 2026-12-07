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
@Table(name = "evaluation_result")
@Getter
@Setter
public class EvaluationResultEntity extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "provider_id", nullable = false)
    private Long providerId;

    @Column(name = "scope", nullable = false)
    private String scope;

    @Column(name = "scope_value", nullable = false)
    private String scopeValue = "";

    @Column(name = "tp", nullable = false)
    private long tp;

    @Column(name = "fp", nullable = false)
    private long fp;

    @Column(name = "fn", nullable = false)
    private long fn;

    @Column(name = "clean_cases", nullable = false)
    private long cleanCases;

    @Column(name = "clean_cases_flagged", nullable = false)
    private long cleanCasesFlagged;

    @Column(name = "total_executions", nullable = false)
    private long totalExecutions;

    @Column(name = "failed_executions", nullable = false)
    private long failedExecutions;

    @Column(name = "skipped_executions", nullable = false)
    private long skippedExecutions;

    @Column(name = "precision_value")
    private Double precisionValue;

    @Column(name = "recall_value")
    private Double recallValue;

    @Column(name = "f1_value")
    private Double f1Value;

    @Column(name = "false_positive_rate")
    private Double falsePositiveRate;

    @Column(name = "severity_weighted_recall")
    private Double severityWeightedRecall;

    @Column(name = "critical_detection_rate")
    private Double criticalDetectionRate;

    @Column(name = "duplicate_rate")
    private Double duplicateRate;

    @Column(name = "avg_latency_ms")
    private Double avgLatencyMs;

    @Column(name = "failure_rate")
    private Double failureRate;

    @Column(name = "cost_per_review")
    private Double costPerReview;

    @Column(name = "cost_per_true_positive")
    private Double costPerTruePositive;

    @Column(name = "actionability_heuristic")
    private Double actionabilityHeuristic;

    @Column(name = "actionability_true_positives")
    private Double actionabilityTruePositives;
}
