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
@Table(name = "review_finding")
@Getter
@Setter
public class ReviewFindingEntity extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "execution_id", nullable = false)
    private Long executionId;

    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "line_start", nullable = false)
    private int lineStart;

    @Column(name = "line_end", nullable = false)
    private int lineEnd;

    @Column(name = "category", nullable = false)
    private String category;

    @Column(name = "severity", nullable = false)
    private String severity;

    @Column(name = "message", nullable = false)
    private String message;

    @Column(name = "root_cause")
    private String rootCause;

    @Column(name = "suggestion")
    private String suggestion;

    @Column(name = "outcome", nullable = false)
    private String outcome;

    @Column(name = "matched_ground_truth_id")
    private Long matchedGroundTruthId;

    @Column(name = "match_score")
    private Double matchScore;
}
