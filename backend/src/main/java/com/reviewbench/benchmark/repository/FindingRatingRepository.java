package com.reviewbench.benchmark.repository;

import com.reviewbench.benchmark.entity.FindingRatingEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FindingRatingRepository extends JpaRepository<FindingRatingEntity, Long> {

    Optional<FindingRatingEntity> findByReviewFindingIdAndReviewer(Long reviewFindingId, String reviewer);

    List<FindingRatingEntity> findByReviewFindingIdIn(Collection<Long> reviewFindingIds);
}
