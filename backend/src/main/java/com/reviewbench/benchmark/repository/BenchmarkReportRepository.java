package com.reviewbench.benchmark.repository;

import com.reviewbench.benchmark.entity.BenchmarkReportEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BenchmarkReportRepository extends JpaRepository<BenchmarkReportEntity, Long> {

    Optional<BenchmarkReportEntity> findByRunId(Long runId);
}
