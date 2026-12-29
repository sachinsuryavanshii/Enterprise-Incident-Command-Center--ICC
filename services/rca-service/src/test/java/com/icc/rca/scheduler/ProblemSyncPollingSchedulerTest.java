package com.icc.rca.scheduler;

import com.icc.rca.service.ProblemService;
import com.icc.rca.servicenow.ServiceNowProblemProperties;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Unit tests for {@link ProblemSyncPollingScheduler}. */
class ProblemSyncPollingSchedulerTest {

    /** Verifies polling skips disabled or mock configurations, triggers when active, and catches errors. */
    @Test
    void skipsPollingWhenDisabledOrMockAndSwallowsPollingErrors() {
        ProblemService problemService = mock(ProblemService.class);
        ServiceNowProblemProperties props = new ServiceNowProblemProperties();
        ProblemSyncPollingScheduler scheduler = new ProblemSyncPollingScheduler(problemService, props);

        props.setEnabled(false);
        scheduler.pollServiceNowProblems();

        props.setEnabled(true);
        props.setMockMode(true);
        scheduler.pollServiceNowProblems();
        verify(problemService, never()).pollUpdatesFromServiceNow();

        props.setMockMode(false);
        scheduler.pollServiceNowProblems();
        verify(problemService).pollUpdatesFromServiceNow();

        doThrow(new RuntimeException("SN offline")).when(problemService).pollUpdatesFromServiceNow();
        scheduler.pollServiceNowProblems();
    }
}
