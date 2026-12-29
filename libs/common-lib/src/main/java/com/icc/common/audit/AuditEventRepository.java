package com.icc.common.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for {@link AuditEvent} persistence.
 */
public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {

    /**
     * Returns a page of audit events ordered from newest to oldest by ID.
     */
    Page<AuditEvent> findAllByOrderByIdDesc(Pageable pageable);
}
