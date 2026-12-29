package com.icc.dashboard.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Aggregated dashboard summary payload combining incident, major incident, and problem statistics.
 */
public record DashboardSummaryResponse(
        IncidentSummary incidents,
        MajorIncidentSummary majorIncidents,
        ProblemSummary problems,
        List<String> unavailable,
        LocalDateTime syncedAt) {

    /**
     * Incident metrics snapshot included in the dashboard summary.
     */
    public record IncidentSummary(long total, long open, long criticalOpen, long resolvedToday,
                                  Map<String, Long> byState, Map<Integer, Long> byPriority,
                                  LocalDateTime syncedAt) {
    }

    /**
     * Major incident metrics snapshot included in the dashboard summary.
     */
    public record MajorIncidentSummary(long total, long active, Map<String, Long> byStatus,
                                       LocalDateTime syncedAt) {
    }

    /**
     * Problem and RCA action metrics snapshot included in the dashboard summary.
     */
    public record ProblemSummary(long total, long open, long openActions, Map<String, Long> byStatus,
                                 LocalDateTime syncedAt) {
    }
}
