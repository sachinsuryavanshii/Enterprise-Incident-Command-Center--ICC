package com.icc.majorincident.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Feign client for fetching incident details from incident-service. */
@FeignClient(name = "incident-service")
public interface IncidentClient {

    /** Fetches an incident by its sys_id or incident number. */
    @GetMapping("/internal/incidents/{id}")
    IncidentDto get(@PathVariable("id") String id);

    /** Snapshot of an incident returned by incident-service internal endpoints. */
    record IncidentDto(
            String snSysId,
            String number,
            String shortDescription,
            int priority,
            String state,
            String stateLabel,
            String reporterSysId,
            String assignedGroupSysId,
            String assignedToSysId,
            String majorIncidentState,
            String linkedProblemSysId) {
    }
}
