package com.icc.rca.scheduler;

import com.icc.rca.service.ProblemService;
import com.icc.rca.servicenow.ServiceNowProblemProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Periodic scheduler polling ServiceNow problem updates into local sync mappings. */
@Component
public class ProblemSyncPollingScheduler {

    private static final Logger log = LoggerFactory.getLogger(ProblemSyncPollingScheduler.class);

    private final ProblemService problemService;
    private final ServiceNowProblemProperties properties;

    /** Creates the polling scheduler with Problem orchestration and ServiceNow properties. */
    public ProblemSyncPollingScheduler(ProblemService problemService, ServiceNowProblemProperties properties) {
        this.problemService = problemService;
        this.properties = properties;
    }

    /** Polls recent ServiceNow Problem changes on a fixed delay when live integration is active. */
    @Scheduled(fixedDelayString = "${servicenow.problem-sync-poll-ms:15000}")
    public void pollServiceNowProblems() {
        if (!properties.isEnabled() || properties.isMockMode()) {
            return;
        }
        try {
            problemService.pollUpdatesFromServiceNow();
        } catch (Exception ex) {
            log.warn("ServiceNow Problem polling sync cycle failed: {}", ex.getMessage());
        }
    }
}
