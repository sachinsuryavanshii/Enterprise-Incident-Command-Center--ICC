package com.icc.dashboard.controller;

import com.icc.common.jwt.Roles;
import com.icc.dashboard.client.IncidentStatsClient;
import com.icc.dashboard.client.IncidentStatsClient.DailyCount;
import com.icc.dashboard.client.IncidentStatsClient.IncidentStats;
import com.icc.dashboard.client.MajorIncidentStatsClient;
import com.icc.dashboard.client.MajorIncidentStatsClient.MajorIncidentStats;
import com.icc.dashboard.client.RcaStatsClient;
import com.icc.dashboard.client.RcaStatsClient.ProblemStats;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DashboardControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${JWT_SECRET}")
    private String jwtSecret;

    @MockitoBean
    private IncidentStatsClient incidentClient;

    @MockitoBean
    private MajorIncidentStatsClient majorIncidentClient;

    @MockitoBean
    private RcaStatsClient rcaClient;

    /**
     * Verifies dashboard endpoints reject unauthenticated callers with 401 and non-admin ITIL users with 403.
     */
    @Test
    void rejectsUnauthenticatedAndNonAdminUsers() throws Exception {
        mockMvc.perform(get("/api/dashboard/summary"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        String itilToken = token("u-priya", "priya@icc.com", List.of("Service Desk"), List.of(Roles.ITIL));
        mockMvc.perform(get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    /**
     * Verifies admin callers receive aggregated summary metrics and partial availability reporting when a service fails.
     */
    @Test
    void returnsAggregatedSummaryAndPartialAvailabilityForAdmin() throws Exception {
        String adminToken = token("u-mohit", "mohit@icc.com",
                List.of(Roles.GROUP_ADMINISTRATION_ICC),
                List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER, Roles.PROBLEM_MANAGER));

        LocalDateTime now = LocalDateTime.now();
        when(incidentClient.stats(eq(7), anyString(), anyString()))
                .thenReturn(new IncidentStats(10, 4, 1, 2,
                        Map.of("NEW", 4L), Map.of(1, 1L),
                        List.of(new DailyCount(LocalDate.now(), 2, 1)), now));
        when(majorIncidentClient.stats(anyString(), anyString()))
                .thenReturn(new MajorIncidentStats(3, 1, Map.of("DECLARED", 1L), now));
        when(rcaClient.stats(anyString(), anyString()))
                .thenThrow(new RuntimeException("RCA timeout"));

        mockMvc.perform(get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header("X-Correlation-Id", "corr-dash-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidents.total").value(10))
                .andExpect(jsonPath("$.majorIncidents.active").value(1))
                .andExpect(jsonPath("$.problems").isEmpty())
                .andExpect(jsonPath("$.unavailable[0]").value("problems"));
    }

    /**
     * Verifies trends return data for valid day windows, 400 for invalid windows, and 503 on downstream failures.
     */
    @Test
    void returnsTrendsForValidDaysAndRejectsInvalidDaysOrDownstreamFailure() throws Exception {
        String adminToken = token("u-mohit", "mohit@icc.com",
                List.of(Roles.GROUP_ADMINISTRATION_ICC),
                List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER, Roles.PROBLEM_MANAGER));

        when(incidentClient.stats(eq(30), anyString(), anyString()))
                .thenReturn(new IncidentStats(5, 2, 0, 1,
                        Map.of("NEW", 2L), Map.of(2, 5L),
                        List.of(new DailyCount(LocalDate.now(), 3, 1)), LocalDateTime.now()));

        mockMvc.perform(get("/api/dashboard/trends?days=30")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header("X-Correlation-Id", "corr-dash-2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(30))
                .andExpect(jsonPath("$.daily[0].created").value(3));

        mockMvc.perform(get("/api/dashboard/trends?days=14")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        when(incidentClient.stats(anyInt(), anyString(), anyString()))
                .thenThrow(new RuntimeException("incident-service down"));
        mockMvc.perform(get("/api/dashboard/trends?days=7")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    /**
     * Builds a signed test JWT carrying the given user sys_id, email, groups, and roles.
     */
    private String token(String sysId, String email, List<String> groups, List<String> roles) {
        return Jwts.builder()
                .subject(sysId)
                .claim("email", email)
                .claim("groups", groups)
                .claim("groupSysIds", List.of("g-" + sysId))
                .claim("roles", roles)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 300_000))
                .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
