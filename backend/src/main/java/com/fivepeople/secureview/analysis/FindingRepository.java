package com.fivepeople.secureview.analysis;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FindingRepository extends JpaRepository<Finding, UUID> {

    List<Finding> findByAnalysisId(UUID analysisId);

    Optional<Finding> findByIdAndAnalysisId(UUID id, UUID analysisId);

    long countByAnalysisIdAndVerdict(UUID analysisId, Verdict verdict);
}
