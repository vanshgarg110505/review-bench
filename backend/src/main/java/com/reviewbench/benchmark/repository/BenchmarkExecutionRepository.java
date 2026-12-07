package com.reviewbench.benchmark.repository;

import com.reviewbench.benchmark.entity.BenchmarkExecutionEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BenchmarkExecutionRepository extends JpaRepository<BenchmarkExecutionEntity, Long> {

    List<BenchmarkExecutionEntity> findByRunId(Long runId);

    Page<BenchmarkExecutionEntity> findByRunId(Long runId, Pageable pageable);
}
