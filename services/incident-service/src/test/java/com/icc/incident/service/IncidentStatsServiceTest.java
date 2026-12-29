package com.icc.incident.service;

import com.icc.common.error.ForbiddenException;
import com.icc.common.jwt.JwtClaims;
import com.icc.common.jwt.Roles;
import com.icc.incident.dto.CallerSummaryResponse;
import com.icc.incident.dto.IncidentStatsResponse;
import com.icc.incident.servicenow.ServiceNowClient;
import com.icc.incident.servicenow.ServiceNowDtos.PagedRemoteIncidents;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowRemoteIncident;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link IncidentStatsService} verifying caller-scoped summaries,
 * employee scope guards, daily trend aggregation, and resilient parsing.
 */
class IncidentStatsServiceTest {

    private static final DateTimeFormatter SN_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    /** Verifies caller summary aggregation for employees and ITIL teams and enforces scope restrictions. */
    @Test
    void computesCallerSummaryAndEnforcesEmployeeScopeRestriction() {
        ServiceNowClient client = mock(ServiceNowClient.class);
        IncidentStatsService statsService = new IncidentStatsService(client);

        JwtClaims employee = new JwtClaims("u-emp", "rohan@icc.com", "Rohan",
                "Employee_ICC", "g-emp", List.of("Employee_ICC"), List.of("g-emp"),
                List.of(Roles.SN_INCIDENT_READ));
        assertThatThrownBy(() -> statsService.summaryForCaller("team", employee))
                .isInstanceOf(ForbiddenException.class);

        when(client.queryIncidents(contains("caller_id=u-emp"), anyInt(), anyInt()))
                .thenReturn(new PagedRemoteIncidents(List.of(
                        item("s1", "INC1", "1", "2", "u-other"),
                        item("s2", "INC2", "2", "1", "u-emp"),
                        item("s3", "INC3", "6", "3", "u-emp")
                ), 3));
        CallerSummaryResponse empSummary = statsService.summaryForCaller("mine", employee);
        assertThat(empSummary.total()).isEqualTo(3);
        assertThat(empSummary.openCount()).isEqualTo(2);
        assertThat(empSummary.newCount()).isEqualTo(1);
        assertThat(empSummary.resolvedCount()).isEqualTo(1);
        assertThat(empSummary.highPriorityCount()).isEqualTo(2);

        JwtClaims itil = new JwtClaims("u-priya", "priya@icc.com", "Priya",
                "Service Desk", "g-sd", List.of("Service Desk"), List.of("g-sd"), List.of(Roles.ITIL));
        when(client.queryIncidents(contains("assignment_groupINg-sd"), anyInt(), anyInt()))
                .thenReturn(new PagedRemoteIncidents(List.of(
                        item("s4", "INC4", "2", "3", "u-priya")
                ), 1));
        CallerSummaryResponse teamSummary = statsService.summaryForCaller("team", itil);
        assertThat(teamSummary.myActiveCount()).isEqualTo(1);
        verify(client).queryIncidents(contains("assignment_groupINg-sd"), anyInt(), anyInt());
    }

    /** Verifies daily created/resolved stats aggregation and fallback behavior on invalid dates or priorities. */
    @Test
    void computesDailyTrendsAndHandlesInvalidDatesOrPrioritiesGracefully() {
        ServiceNowClient client = mock(ServiceNowClient.class);
        IncidentStatsService statsService = new IncidentStatsService(client);

        LocalDate today = LocalDate.now();
        String todayUtc = SN_UTC.format(LocalDateTime.of(today.getYear(), today.getMonth(), today.getDayOfMonth(), 10, 0)
                .atZone(ZoneId.systemDefault()).toInstant());
        String oldUtc = SN_UTC.format(today.minusDays(20).atStartOfDay(ZoneId.systemDefault()).toInstant());

        when(client.queryIncidents(anyString(), anyInt(), anyInt()))
                .thenReturn(new PagedRemoteIncidents(List.of(
                        itemWithDates("s1", "1", "1", todayUtc, ""),
                        itemWithDates("s2", "6", "bad-prio", todayUtc, todayUtc),
                        itemWithDates("s3", "2", "2", "not-a-date", oldUtc)
                ), 3));

        IncidentStatsResponse stats = statsService.stats(7, today);
        assertThat(stats.total()).isEqualTo(3);
        assertThat(stats.open()).isEqualTo(2);
        assertThat(stats.criticalOpen()).isEqualTo(1);
        assertThat(stats.resolvedToday()).isEqualTo(1);
        assertThat(stats.daily()).hasSize(7);
        assertThat(stats.daily().get(stats.daily().size() - 1).created()).isEqualTo(2);
        assertThat(stats.daily().get(stats.daily().size() - 1).resolved()).isEqualTo(1);
    }

    /** Builds a remote incident fixture with the given state, priority, and assignee. */
    private static ServiceNowRemoteIncident item(String sysId, String number, String state, String prio, String assignedTo) {
        return new ServiceNowRemoteIncident(sysId, number, "Short", "Desc", state, state,
                "2", "2", prio, "Network", "network", "", "", "g-sd", "Service Desk",
                assignedTo, assignedTo, "u-emp", "Rohan", "", "", "", "", "", "", "", "",
                "", "", "", "", "", "", number, "2026-12-01 09:00:00", "", "", "2026-12-01 09:00:00");
    }

    /** Builds a remote incident fixture with custom {@code createdOn} and {@code resolvedAt} timestamps. */
    private static ServiceNowRemoteIncident itemWithDates(String sysId, String state, String prio,
                                                          String createdOn, String resolvedAt) {
        return new ServiceNowRemoteIncident(sysId, "INC-" + sysId, "Short", "Desc", state, state,
                "1", "1", prio, "Network", "network", "", "", "g-sd", "Service Desk",
                "u1", "Priya", "u-emp", "Rohan", "", "", "", "", "", "", "", "",
                "", "", "", "", "", "", sysId, createdOn, resolvedAt, "", createdOn);
    }
}
