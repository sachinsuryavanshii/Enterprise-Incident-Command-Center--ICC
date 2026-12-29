package com.icc.incident.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Feign client for notifying major-incident-service when an incident is declared or updated as a Major Incident.
 */
@FeignClient(name = "major-incident-service")
public interface MajorIncidentSyncClient {

    /**
     * Triggers synchronization of a Major Incident record in major-incident-service.
     *
     * @param sysId ServiceNow {@code sys_id} of the incident
     * @param actorSysId optional ServiceNow {@code sys_id} of the user performing the action
     */
    @PostMapping("/internal/major-incidents/sync/{sysId}")
    void sync(@PathVariable("sysId") String sysId,
              @RequestParam(value = "actorSysId", required = false) String actorSysId);
}
