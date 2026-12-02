package com.example.autocase.automation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ValidationRunRepository extends JpaRepository<ValidationRun, UUID> {
    Optional<ValidationRun> findFirstByGenerationRequestIdOrderByCompletedAtDesc(UUID requestId);
    long countByStatusIgnoreCase(String status);
    long countByGenerationRequestUserIdAndStatusIgnoreCase(UUID userId, String status);
}
