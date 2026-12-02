package com.example.autocase.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AuditEventRepository extends JpaRepository<AuditEvent, UUID> {
    List<AuditEvent> findTop20ByOrderByCreatedAtDesc();

    List<AuditEvent> findTop100ByOrderByCreatedAtDesc();
}
