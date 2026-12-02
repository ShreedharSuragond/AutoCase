package com.example.autocase.automation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface GitDeliveryRepository extends JpaRepository<GitDelivery, UUID> {
    Optional<GitDelivery> findFirstByGenerationRequestIdOrderByDeliveredAtDesc(UUID requestId);
    long countByGenerationRequestUserIdAndStatusIgnoreCase(UUID userId, String status);
}
