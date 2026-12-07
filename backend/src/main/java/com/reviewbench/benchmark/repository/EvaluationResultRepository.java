package com.reviewbench.benchmark.repository;

import com.reviewbench.benchmark.entity.EvaluationResultEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationResultRepository extends JpaRepository<EvaluationResultEntity, Long> {

    List<EvaluationResultEntity> findByRunId(Long runId);

    List<EvaluationResultEntity> findByProviderIdAndScope(Long providerId, String scope);
}
