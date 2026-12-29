package com.icc.common.audit;

import java.time.LocalDateTime;

/**
 * API response projection representing a persisted {@link AuditEvent}.
 */
public record AuditEventResponse(
        Long id,
        String actorSysId,
        String action,
        String entityType,
        String entityRef,
        String details,
        String correlationId,
        LocalDateTime createdAt) {
}
