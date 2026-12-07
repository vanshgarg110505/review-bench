package com.reviewbench.benchmark.repository;

import com.reviewbench.benchmark.entity.GroundTruthFindingEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GroundTruthFindingRepository extends JpaRepository<GroundTruthFindingEntity, Long> {

    List<GroundTruthFindingEntity> findByCaseId(Long caseId);
}
