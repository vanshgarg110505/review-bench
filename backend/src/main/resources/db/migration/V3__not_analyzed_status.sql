ALTER TABLE benchmark_execution DROP CONSTRAINT benchmark_execution_status_check;
ALTER TABLE benchmark_execution
    ADD CONSTRAINT ck_execution_status
    CHECK (status IN ('OK', 'TIMEOUT', 'ERROR', 'UNAVAILABLE', 'MALFORMED', 'NOT_ANALYZED', 'SKIPPED'));
