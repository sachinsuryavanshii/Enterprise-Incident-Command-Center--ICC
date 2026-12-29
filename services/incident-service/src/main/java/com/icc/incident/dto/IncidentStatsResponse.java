package com.icc.incident.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Administrative incident KPI summary with breakdowns by state, priority, and daily volume. */
public record IncidentStatsResponse(
        long total,
        long open,
        long criticalOpen,
        long resolvedToday,
        Map<String, Long> byState,
        Map<Integer, Long> byPriority,
        List<DailyCount> daily,
        LocalDateTime syncedAt) {

    /** Created and resolved incident counts for a single calendar day. */
    public record DailyCount(LocalDate date, long created, long resolved) {
    }
}
