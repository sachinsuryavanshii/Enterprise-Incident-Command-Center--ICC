package com.icc.dashboard.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Feign client for querying incident summary and trend statistics from {@code incident-service}.
 */
@FeignClient(name = "incident-service")
public interface IncidentStatsClient {

    /**
     * Fetches aggregated incident statistics and daily trend counts for the specified lookback window.
     */
    @GetMapping("/internal/incidents/stats")
    IncidentStats stats(@RequestParam("days") int days,
                        @RequestHeader("Authorization") String authorization,
                        @RequestHeader("X-Correlation-Id") String correlationId);

    /**
     * Aggregated incident statistics returned by {@code incident-service}.
     */
    record IncidentStats(long total, long open, long criticalOpen, long resolvedToday,
                         Map<String, Long> byState, Map<Integer, Long> byPriority,
                         List<DailyCount> daily, LocalDateTime syncedAt) {
    }

    /**
     * Daily created and resolved incident counts for a single calendar date.
     */
    record DailyCount(LocalDate date, long created, long resolved) {
    }
}
