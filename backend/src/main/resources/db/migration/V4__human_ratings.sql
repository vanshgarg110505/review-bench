-- Human actionability ratings. Deliberately a separate table: these are qualitative judgements by a named reviewer
-- and must never be mixed into the objectively measured metrics in evaluation_result.
CREATE TABLE finding_rating (
    id                BIGSERIAL PRIMARY KEY,
    review_finding_id BIGINT       NOT NULL REFERENCES review_finding (id) ON DELETE CASCADE,
    reviewer          VARCHAR(128) NOT NULL,
    specificity       INT          NOT NULL CHECK (specificity BETWEEN 0 AND 3),
    location          INT          NOT NULL CHECK (location BETWEEN 0 AND 3),
    explanation       INT          NOT NULL CHECK (explanation BETWEEN 0 AND 3),
    remediation       INT          NOT NULL CHECK (remediation BETWEEN 0 AND 3),
    notes             VARCHAR(1000),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by        VARCHAR(128),
    CONSTRAINT uq_rating_per_reviewer UNIQUE (review_finding_id, reviewer)
);
CREATE INDEX idx_rating_finding ON finding_rating (review_finding_id);
