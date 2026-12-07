-- ReviewBench initial schema. All tables carry audit timestamps; secrets are stored encrypted only.

CREATE TABLE provider (
    id            BIGSERIAL PRIMARY KEY,
    provider_key  VARCHAR(64)  NOT NULL UNIQUE,
    display_name  VARCHAR(128) NOT NULL,
    kind          VARCHAR(32)  NOT NULL CHECK (kind IN ('MOCK', 'LOCAL_STATIC', 'EXTERNAL')),
    synthetic     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by    VARCHAR(128)
);

CREATE TABLE provider_configuration (
    id                BIGSERIAL PRIMARY KEY,
    provider_id       BIGINT      NOT NULL REFERENCES provider (id),
    version           INT         NOT NULL,
    settings_json     TEXT        NOT NULL DEFAULT '{}',
    encrypted_secret  TEXT,
    price_in_per_1k   NUMERIC(12, 6),
    price_out_per_1k  NUMERIC(12, 6),
    enabled           BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by        VARCHAR(128),
    CONSTRAINT uq_provider_config_version UNIQUE (provider_id, version)
);

CREATE TABLE benchmark_dataset (
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(128) NOT NULL,
    version       VARCHAR(32)  NOT NULL,
    description   TEXT,
    content_hash  VARCHAR(64)  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by    VARCHAR(128),
    CONSTRAINT uq_dataset_name_version UNIQUE (name, version)
);

CREATE TABLE benchmark_case (
    id             BIGSERIAL PRIMARY KEY,
    dataset_id     BIGINT       NOT NULL REFERENCES benchmark_dataset (id),
    case_key       VARCHAR(64)  NOT NULL,
    language       VARCHAR(32)  NOT NULL,
    category       VARCHAR(48)  NOT NULL,
    severity       VARCHAR(16)  NOT NULL,
    clean          BOOLEAN      NOT NULL,
    description    TEXT         NOT NULL,
    file_path      VARCHAR(512) NOT NULL,
    original_code  TEXT         NOT NULL,
    modified_code  TEXT         NOT NULL,
    git_diff       TEXT         NOT NULL,
    explanation    TEXT,
    remediation    TEXT,
    verified_by    VARCHAR(256),
    verified_at    VARCHAR(32),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by     VARCHAR(128),
    CONSTRAINT uq_case_key UNIQUE (dataset_id, case_key)
);
CREATE INDEX idx_case_dataset ON benchmark_case (dataset_id);
CREATE INDEX idx_case_filters ON benchmark_case (language, category, severity);

CREATE TABLE ground_truth_finding (
    id           BIGSERIAL PRIMARY KEY,
    case_id      BIGINT       NOT NULL REFERENCES benchmark_case (id) ON DELETE CASCADE,
    file_path    VARCHAR(512) NOT NULL,
    line_start   INT          NOT NULL,
    line_end     INT          NOT NULL,
    category     VARCHAR(48)  NOT NULL,
    severity     VARCHAR(16)  NOT NULL,
    message      TEXT         NOT NULL,
    root_cause   TEXT,
    remediation  TEXT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by   VARCHAR(128),
    CONSTRAINT ck_gt_lines CHECK (line_start >= 1 AND line_end >= line_start)
);
CREATE INDEX idx_gt_case ON ground_truth_finding (case_id);

CREATE TABLE benchmark_run (
    id                 BIGSERIAL PRIMARY KEY,
    dataset_id         BIGINT       NOT NULL REFERENCES benchmark_dataset (id),
    status             VARCHAR(16)  NOT NULL CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED')),
    config_json        TEXT         NOT NULL,
    config_hash        VARCHAR(64)  NOT NULL,
    dataset_hash       VARCHAR(64)  NOT NULL,
    app_version        VARCHAR(32)  NOT NULL,
    total_executions   INT          NOT NULL DEFAULT 0,
    completed_executions INT        NOT NULL DEFAULT 0,
    warnings_json      TEXT         NOT NULL DEFAULT '[]',
    error_message      TEXT,
    started_at         TIMESTAMPTZ,
    finished_at        TIMESTAMPTZ,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by         VARCHAR(128)
);
CREATE INDEX idx_run_dataset ON benchmark_run (dataset_id);
CREATE INDEX idx_run_status ON benchmark_run (status);
CREATE INDEX idx_run_created ON benchmark_run (created_at DESC);

CREATE TABLE benchmark_execution (
    id                    BIGSERIAL PRIMARY KEY,
    run_id                BIGINT       NOT NULL REFERENCES benchmark_run (id) ON DELETE CASCADE,
    case_id               BIGINT       NOT NULL REFERENCES benchmark_case (id),
    provider_id           BIGINT       NOT NULL REFERENCES provider (id),
    provider_config_id    BIGINT       REFERENCES provider_configuration (id),
    repeat_index          INT          NOT NULL,
    status                VARCHAR(16)  NOT NULL
        CHECK (status IN ('OK', 'TIMEOUT', 'ERROR', 'UNAVAILABLE', 'MALFORMED', 'SKIPPED')),
    latency_ms            BIGINT       NOT NULL,
    tokens_in             BIGINT,
    tokens_out            BIGINT,
    cost_usd              NUMERIC(12, 6),
    error_message         TEXT,
    raw_response          TEXT,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by            VARCHAR(128),
    CONSTRAINT uq_execution UNIQUE (run_id, case_id, provider_id, repeat_index)
);
CREATE INDEX idx_exec_run_provider ON benchmark_execution (run_id, provider_id);
CREATE INDEX idx_exec_case ON benchmark_execution (case_id);

CREATE TABLE review_finding (
    id                       BIGSERIAL PRIMARY KEY,
    execution_id             BIGINT       NOT NULL REFERENCES benchmark_execution (id) ON DELETE CASCADE,
    file_path                VARCHAR(512) NOT NULL,
    line_start               INT          NOT NULL,
    line_end                 INT          NOT NULL,
    category                 VARCHAR(48)  NOT NULL,
    severity                 VARCHAR(16)  NOT NULL,
    message                  TEXT         NOT NULL,
    root_cause               TEXT,
    suggestion               TEXT,
    outcome                  VARCHAR(16)  NOT NULL CHECK (outcome IN ('TRUE_POSITIVE', 'FALSE_POSITIVE', 'DUPLICATE')),
    matched_ground_truth_id  BIGINT       REFERENCES ground_truth_finding (id),
    match_score              DOUBLE PRECISION,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by               VARCHAR(128)
);
CREATE INDEX idx_finding_execution ON review_finding (execution_id);
CREATE INDEX idx_finding_outcome ON review_finding (outcome);

CREATE TABLE evaluation_result (
    id                       BIGSERIAL PRIMARY KEY,
    run_id                   BIGINT      NOT NULL REFERENCES benchmark_run (id) ON DELETE CASCADE,
    provider_id              BIGINT      NOT NULL REFERENCES provider (id),
    scope                    VARCHAR(16) NOT NULL CHECK (scope IN ('OVERALL', 'CATEGORY', 'LANGUAGE')),
    scope_value              VARCHAR(64) NOT NULL DEFAULT '',
    tp                       BIGINT      NOT NULL,
    fp                       BIGINT      NOT NULL,
    fn                       BIGINT      NOT NULL,
    clean_cases              BIGINT      NOT NULL,
    clean_cases_flagged      BIGINT      NOT NULL,
    total_executions         BIGINT      NOT NULL,
    failed_executions        BIGINT      NOT NULL,
    skipped_executions       BIGINT      NOT NULL,
    precision_value          DOUBLE PRECISION,
    recall_value             DOUBLE PRECISION,
    f1_value                 DOUBLE PRECISION,
    false_positive_rate      DOUBLE PRECISION,
    severity_weighted_recall DOUBLE PRECISION,
    critical_detection_rate  DOUBLE PRECISION,
    duplicate_rate           DOUBLE PRECISION,
    avg_latency_ms           DOUBLE PRECISION,
    failure_rate             DOUBLE PRECISION,
    cost_per_review          DOUBLE PRECISION,
    cost_per_true_positive   DOUBLE PRECISION,
    created_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by               VARCHAR(128),
    CONSTRAINT uq_eval_scope UNIQUE (run_id, provider_id, scope, scope_value)
);
CREATE INDEX idx_eval_run ON evaluation_result (run_id);
CREATE INDEX idx_eval_provider ON evaluation_result (provider_id);

CREATE TABLE benchmark_report (
    id              BIGSERIAL PRIMARY KEY,
    run_id          BIGINT       NOT NULL UNIQUE REFERENCES benchmark_run (id) ON DELETE CASCADE,
    format_version  VARCHAR(16)  NOT NULL,
    json_payload    TEXT         NOT NULL,
    checksum        VARCHAR(64)  NOT NULL,
    generated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by      VARCHAR(128)
);
