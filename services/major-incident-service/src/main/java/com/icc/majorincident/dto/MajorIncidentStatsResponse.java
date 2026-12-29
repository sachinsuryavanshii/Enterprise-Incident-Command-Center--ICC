package com.icc.majorincident.dto;

import java.time.LocalDateTime;
import java.util.Map;

/** Aggregate Major Incident counts grouped by lifecycle status. */
public record MajorIncidentStatsResponse(
        long total,
        long active,
        Map<String, Long> byStatus,
        LocalDateTime syncedAt) {
}
