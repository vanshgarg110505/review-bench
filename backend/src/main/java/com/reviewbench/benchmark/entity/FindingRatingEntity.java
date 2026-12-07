package com.reviewbench.benchmark.entity;

import com.reviewbench.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "finding_rating")
@Getter
@Setter
public class FindingRatingEntity extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "review_finding_id", nullable = false)
    private Long reviewFindingId;

    @Column(nullable = false)
    private String reviewer;

    @Column(nullable = false)
    private int specificity;

    @Column(nullable = false)
    private int location;

    @Column(nullable = false)
    private int explanation;

    @Column(nullable = false)
    private int remediation;

    private String notes;
}
