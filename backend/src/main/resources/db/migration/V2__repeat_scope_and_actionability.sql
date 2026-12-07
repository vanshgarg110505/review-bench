-- Per-repeat result rows (scope REPEAT, scope_value = repeat index) enable variance reporting.
ALTER TABLE evaluation_result DROP CONSTRAINT evaluation_result_scope_check;
ALTER TABLE evaluation_result
    ADD CONSTRAINT ck_eval_scope CHECK (scope IN ('OVERALL', 'CATEGORY', 'LANGUAGE', 'REPEAT'));

-- Heuristic (automated, NOT human-judged) actionability scores in [0, 1]; see docs/BENCHMARK_METHODOLOGY.md.
ALTER TABLE evaluation_result ADD COLUMN actionability_heuristic DOUBLE PRECISION;
ALTER TABLE evaluation_result ADD COLUMN actionability_true_positives DOUBLE PRECISION;
