package com.fivepeople.secureview.analysis;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface AnalysisRepository extends JpaRepository<Analysis, UUID> {

    /** 핵심: "이 작업 ID" 이면서 "주인이 나"인 것만 찾는다. 남의 작업이면 빈 결과 → 404 */
    Optional<Analysis> findByIdAndUserId(UUID id, UUID userId);

    Page<Analysis> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    boolean existsByUserIdAndStatusIn(UUID userId, Collection<JobStatus> statuses);
}
