package com.reviewbench.benchmark.repository;

import com.reviewbench.benchmark.entity.BenchmarkCaseEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BenchmarkCaseRepository extends JpaRepository<BenchmarkCaseEntity, Long> {

    List<BenchmarkCaseEntity> findByDatasetIdOrderByCaseKey(Long datasetId);

    Page<BenchmarkCaseEntity> findByDatasetId(Long datasetId, Pageable pageable);

    Optional<BenchmarkCaseEntity> findByDatasetIdAndCaseKey(Long datasetId, String caseKey);
}
