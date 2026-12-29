package com.icc.dashboard.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Feign client for querying major incident statistics from {@code major-incident-service}.
 */
@FeignClient(name = "major-incident-service")
public interface MajorIncidentStatsClient {

    /**
     * Fetches aggregated major incident totals and status breakdown counts.
     */
    @GetMapping("/internal/major-incidents/stats")
    MajorIncidentStats stats(@RequestHeader("Authorization") String authorization,
                             @RequestHeader("X-Correlation-Id") String correlationId);

    /**
     * Aggregated major incident statistics returned by {@code major-incident-service}.
     */
    record MajorIncidentStats(long total, long active, Map<String, Long> byStatus, LocalDateTime syncedAt) {
    }
}
