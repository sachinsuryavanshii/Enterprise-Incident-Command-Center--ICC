package com.icc.rca.dto;

import java.time.LocalDateTime;
import java.util.Map;

/** Aggregate Problem and open corrective action statistics grouped by status. */
public record ProblemStatsResponse(
        long total,
        long open,
        long openActions,
        Map<String, Long> byStatus,
        LocalDateTime syncedAt) {
}
