package com.reviewbench.dataset;

import com.reviewbench.benchmark.entity.BenchmarkCaseEntity;
import com.reviewbench.benchmark.entity.BenchmarkDatasetEntity;
import com.reviewbench.benchmark.entity.GroundTruthFindingEntity;
import com.reviewbench.benchmark.repository.BenchmarkCaseRepository;
import com.reviewbench.benchmark.repository.BenchmarkDatasetRepository;
import com.reviewbench.benchmark.repository.GroundTruthFindingRepository;
import com.reviewbench.configuration.ReviewBenchProperties;
import com.reviewbench.dataset.DatasetLoader.LoadedDataset;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Holds the version-controlled dataset in memory and mirrors it into the database at startup.
 * A published (name, version) is immutable: if the content hash differs from what is stored,
 * startup fails so results are never silently attributed to changed data.
 */
@Service
public class DatasetService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DatasetService.class);

    private final LoadedDataset dataset;
    private final BenchmarkDatasetRepository datasets;
    private final BenchmarkCaseRepository cases;
    private final GroundTruthFindingRepository truths;

    private volatile Long datasetId;
    private volatile Map<String, Long> caseIds = Map.of();
    private volatile Map<String, List<Long>> groundTruthIds = Map.of();

    public DatasetService(ReviewBenchProperties props, BenchmarkDatasetRepository datasets,
                          BenchmarkCaseRepository cases, GroundTruthFindingRepository truths) throws IOException {
        this.dataset = new DatasetLoader().load(props.dataset());
        this.datasets = datasets;
        this.cases = cases;
        this.truths = truths;
    }

    @Override
    public void run(ApplicationArguments args) {
        sync();
    }

    @Transactional
    public void sync() {
        var meta = dataset.meta();
        BenchmarkDatasetEntity entity = datasets.findByNameAndVersion(meta.name(), meta.version()).orElse(null);
        if (entity != null && !entity.getContentHash().equals(dataset.contentHash())) {
            throw new IllegalStateException("Dataset " + meta.name() + " " + meta.version()
                    + " already exists with different content. Published versions are immutable; bump the version.");
        }
        Map<String, Long> caseMap = new HashMap<>();
        Map<String, List<Long>> gtMap = new HashMap<>();
        if (entity == null) {
            entity = new BenchmarkDatasetEntity();
            entity.setName(meta.name());
            entity.setVersion(meta.version());
            entity.setDescription(meta.description());
            entity.setContentHash(dataset.contentHash());
            entity = datasets.save(entity);
            for (BenchmarkCaseDefinition c : dataset.cases()) {
                BenchmarkCaseEntity ce = cases.save(toEntity(entity.getId(), c));
                caseMap.put(c.id(), ce.getId());
                gtMap.put(c.id(), saveTruths(ce.getId(), c));
            }
            log.info("Imported dataset {} {} with {} cases", meta.name(), meta.version(), dataset.cases().size());
        } else {
            for (BenchmarkCaseEntity ce : cases.findByDatasetIdOrderByCaseKey(entity.getId())) {
                caseMap.put(ce.getCaseKey(), ce.getId());
                gtMap.put(ce.getCaseKey(), truths.findByCaseId(ce.getId()).stream()
                        .sorted(java.util.Comparator.comparingLong(GroundTruthFindingEntity::getId))
                        .map(GroundTruthFindingEntity::getId).toList());
            }
            log.info("Dataset {} {} already imported ({} cases)", meta.name(), meta.version(), caseMap.size());
        }
        this.datasetId = entity.getId();
        this.caseIds = Map.copyOf(caseMap);
        this.groundTruthIds = Map.copyOf(gtMap);
    }

    private List<Long> saveTruths(Long caseId, BenchmarkCaseDefinition c) {
        return c.expectedFindings().stream().map(e -> {
            GroundTruthFindingEntity g = new GroundTruthFindingEntity();
            g.setCaseId(caseId);
            g.setFilePath(c.filePath());
            g.setLineStart(e.lineStart());
            g.setLineEnd(e.lineEnd());
            g.setCategory(e.category().name());
            g.setSeverity(e.severity().name());
            g.setMessage(e.message());
            g.setRootCause(e.rootCause());
            g.setRemediation(e.remediation());
            return truths.save(g).getId();
        }).toList();
    }

    private static BenchmarkCaseEntity toEntity(Long datasetId, BenchmarkCaseDefinition c) {
        BenchmarkCaseEntity e = new BenchmarkCaseEntity();
        e.setDatasetId(datasetId);
        e.setCaseKey(c.id());
        e.setLanguage(c.language());
        e.setCategory(c.category().name());
        e.setSeverity(c.severity().name());
        e.setClean(c.clean());
        e.setDescription(c.description());
        e.setFilePath(c.filePath());
        e.setOriginalCode(c.originalCode());
        e.setModifiedCode(c.modifiedCode());
        e.setGitDiff(c.gitDiff());
        e.setExplanation(c.explanation());
        e.setRemediation(c.remediation());
        e.setVerifiedBy(c.verifiedBy());
        e.setVerifiedAt(c.verifiedAt());
        return e;
    }

    public LoadedDataset dataset() {
        return dataset;
    }

    public Long datasetId() {
        return datasetId;
    }

    public Map<String, Long> caseIds() {
        return caseIds;
    }

    public Map<String, List<Long>> groundTruthIds() {
        return groundTruthIds;
    }
}
