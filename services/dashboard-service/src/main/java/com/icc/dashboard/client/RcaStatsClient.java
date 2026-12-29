package com.icc.dashboard.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Feign client for querying problem and RCA action statistics from {@code rca-service}.
 */
@FeignClient(name = "rca-service")
public interface RcaStatsClient {

    /**
     * Fetches aggregated problem and open RCA action counts grouped by status.
     */
    @GetMapping("/internal/problems/stats")
    ProblemStats stats(@RequestHeader("Authorization") String authorization,
                       @RequestHeader("X-Correlation-Id") String correlationId);

    /**
     * Aggregated problem and RCA action statistics returned by {@code rca-service}.
     */
    record ProblemStats(long total, long open, long openActions, Map<String, Long> byStatus, LocalDateTime syncedAt) {
    }
}
