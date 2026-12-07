package com.reviewbench.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.reviewbench.benchmark.entity.BenchmarkCaseEntity;
import com.reviewbench.benchmark.entity.BenchmarkDatasetEntity;
import com.reviewbench.benchmark.entity.BenchmarkExecutionEntity;
import com.reviewbench.benchmark.entity.BenchmarkRunEntity;
import com.reviewbench.benchmark.entity.EvaluationResultEntity;
import com.reviewbench.benchmark.entity.GroundTruthFindingEntity;
import com.reviewbench.benchmark.entity.ProviderEntity;
import com.reviewbench.benchmark.entity.ReviewFindingEntity;
import com.reviewbench.benchmark.repository.BenchmarkCaseRepository;
import com.reviewbench.benchmark.repository.BenchmarkDatasetRepository;
import com.reviewbench.benchmark.repository.BenchmarkExecutionRepository;
import com.reviewbench.benchmark.repository.BenchmarkRunRepository;
import com.reviewbench.benchmark.repository.EvaluationResultRepository;
import com.reviewbench.benchmark.repository.GroundTruthFindingRepository;
import com.reviewbench.benchmark.repository.ProviderRepository;
import com.reviewbench.benchmark.repository.ReviewFindingRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Runs the real Flyway migration on PostgreSQL and lets Hibernate validate every entity against it. */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class PersistenceIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired ProviderRepository providers;
    @Autowired BenchmarkDatasetRepository datasets;
    @Autowired BenchmarkCaseRepository cases;
    @Autowired GroundTruthFindingRepository truths;
    @Autowired BenchmarkRunRepository runs;
    @Autowired BenchmarkExecutionRepository executions;
    @Autowired ReviewFindingRepository findings;
    @Autowired EvaluationResultRepository results;

    private ProviderEntity provider(String key) {
        ProviderEntity p = new ProviderEntity();
        p.setProviderKey(key);
        p.setDisplayName(key);
        p.setKind("MOCK");
        p.setSynthetic(true);
        return providers.saveAndFlush(p);
    }

    private BenchmarkDatasetEntity dataset(String version) {
        BenchmarkDatasetEntity d = new BenchmarkDatasetEntity();
        d.setName("core");
        d.setVersion(version);
        d.setContentHash("abc");
        return datasets.saveAndFlush(d);
    }

    private BenchmarkCaseEntity benchmarkCase(Long datasetId, String key) {
        BenchmarkCaseEntity c = new BenchmarkCaseEntity();
        c.setDatasetId(datasetId);
        c.setCaseKey(key);
        c.setLanguage("java");
        c.setCategory("SQL_INJECTION");
        c.setSeverity("CRITICAL");
        c.setClean(false);
        c.setDescription("d");
        c.setFilePath("A.java");
        c.setOriginalCode("o");
        c.setModifiedCode("m");
        c.setGitDiff("diff");
        return cases.saveAndFlush(c);
    }

    @Test
    void fullRunGraphPersistsAndReadsBackWithAuditFields() {
        ProviderEntity p = provider("mock-a");
        BenchmarkDatasetEntity d = dataset("1.0.0");
        BenchmarkCaseEntity c = benchmarkCase(d.getId(), "RB-1");

        GroundTruthFindingEntity gt = new GroundTruthFindingEntity();
        gt.setCaseId(c.getId());
        gt.setFilePath("A.java");
        gt.setLineStart(3);
        gt.setLineEnd(4);
        gt.setCategory("SQL_INJECTION");
        gt.setSeverity("CRITICAL");
        gt.setMessage("m");
        truths.saveAndFlush(gt);

        BenchmarkRunEntity run = new BenchmarkRunEntity();
        run.setDatasetId(d.getId());
        run.setStatus("COMPLETED");
        run.setConfigJson("{}");
        run.setConfigHash("h");
        run.setDatasetHash("abc");
        run.setAppVersion("0.1.0");
        runs.saveAndFlush(run);

        BenchmarkExecutionEntity ex = new BenchmarkExecutionEntity();
        ex.setRunId(run.getId());
        ex.setCaseId(c.getId());
        ex.setProviderId(p.getId());
        ex.setRepeatIndex(0);
        ex.setStatus("TIMEOUT");
        ex.setLatencyMs(100);
        ex.setErrorMessage("Timed out");
        executions.saveAndFlush(ex);

        ReviewFindingEntity f = new ReviewFindingEntity();
        f.setExecutionId(ex.getId());
        f.setFilePath("A.java");
        f.setLineStart(3);
        f.setLineEnd(3);
        f.setCategory("SQL_INJECTION");
        f.setSeverity("HIGH");
        f.setMessage("m");
        f.setOutcome("TRUE_POSITIVE");
        f.setMatchedGroundTruthId(gt.getId());
        findings.saveAndFlush(f);

        EvaluationResultEntity er = new EvaluationResultEntity();
        er.setRunId(run.getId());
        er.setProviderId(p.getId());
        er.setScope("OVERALL");
        er.setTp(1);
        results.saveAndFlush(er);

        assertThat(executions.findByRunId(run.getId())).singleElement()
                .satisfies(e -> assertThat(e.getStatus()).isEqualTo("TIMEOUT"));
        assertThat(findings.findByExecutionIdIn(List.of(ex.getId()))).hasSize(1);
        assertThat(results.findByRunId(run.getId())).singleElement()
                .satisfies(e -> assertThat(e.getPrecisionValue()).isNull());
        assertThat(p.getCreatedAt()).isNotNull();
        assertThat(p.getUpdatedAt()).isNotNull();
        assertThat(datasets.findByNameAndVersion("core", "1.0.0")).isPresent();
    }

    @Test
    void duplicateProviderKeyIsRejected() {
        provider("dup");
        assertThatThrownBy(() -> provider("dup")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void duplicateCaseKeyWithinDatasetIsRejected() {
        BenchmarkDatasetEntity d = dataset("2.0.0");
        benchmarkCase(d.getId(), "RB-X");
        assertThatThrownBy(() -> benchmarkCase(d.getId(), "RB-X")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void foreignKeysAreEnforced() {
        BenchmarkCaseEntity orphan = new BenchmarkCaseEntity();
        orphan.setDatasetId(999_999L);
        orphan.setCaseKey("RB-ORPHAN");
        orphan.setLanguage("java");
        orphan.setCategory("OTHER");
        orphan.setSeverity("LOW");
        orphan.setDescription("d");
        orphan.setFilePath("A.java");
        orphan.setOriginalCode("o");
        orphan.setModifiedCode("m");
        orphan.setGitDiff("d");
        assertThatThrownBy(() -> cases.saveAndFlush(orphan)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void checkConstraintsRejectInvalidStatus() {
        ProviderEntity p = provider("chk");
        BenchmarkDatasetEntity d = dataset("3.0.0");
        BenchmarkCaseEntity c = benchmarkCase(d.getId(), "RB-C");
        BenchmarkRunEntity run = new BenchmarkRunEntity();
        run.setDatasetId(d.getId());
        run.setStatus("RUNNING");
        run.setConfigJson("{}");
        run.setConfigHash("h");
        run.setDatasetHash("abc");
        run.setAppVersion("0.1.0");
        runs.saveAndFlush(run);

        BenchmarkExecutionEntity ex = new BenchmarkExecutionEntity();
        ex.setRunId(run.getId());
        ex.setCaseId(c.getId());
        ex.setProviderId(p.getId());
        ex.setStatus("WHATEVER");
        assertThatThrownBy(() -> executions.saveAndFlush(ex)).isInstanceOf(DataIntegrityViolationException.class);
    }
}
