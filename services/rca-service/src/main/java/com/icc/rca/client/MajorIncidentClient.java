package com.icc.rca.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Feign client for retrieving Major Incident metadata from major-incident-service. */
@FeignClient(name = "major-incident-service")
public interface MajorIncidentClient {

    /** Fetches internal Major Incident summary details by sys_id, incident number, or MI number. */
    @GetMapping("/internal/major-incidents/{id}")
    MajorIncidentDto get(@PathVariable("id") String id);

    /** Compact Major Incident summary returned by major-incident-service internal endpoints. */
    record MajorIncidentDto(String snSysId, String incidentNumber, String majorIncidentNumber, String summary, String status) {
    }
}
