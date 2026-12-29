package com.icc.majorincident.controller;

import com.icc.common.error.ConflictException;
import com.icc.common.jwt.Roles;
import com.icc.majorincident.client.IncidentClient;
import com.icc.majorincident.client.IncidentClient.IncidentDto;
import com.icc.majorincident.servicenow.ServiceNowMajorIncidentClient;
import com.icc.majorincident.servicenow.ServiceNowMajorIncidentClient.PagedMajorIncidents;
import com.icc.majorincident.servicenow.ServiceNowMajorIncidentClient.SnMajorIncident;
import com.icc.majorincident.servicenow.ServiceNowMajorIncidentClient.SnTimelineEntry;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Integration tests for Major Incident public and internal REST endpoints. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MajorIncidentControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${JWT_SECRET}")
    private String jwtSecret;

    @MockitoBean
    private ServiceNowMajorIncidentClient snClient;

    @MockitoBean
    private IncidentClient incidentClient;

    private String itilToken;
    private String mimOnlyToken;
    private String adminMimToken;

    /** Initializes signed JWT tokens representing ITIL, MIM, and admin-MIM callers. */
    @BeforeEach
    void setUp() {
        itilToken = token("u-priya", "priya@icc.com", "Priya", "Service Desk", "g-sd", List.of(Roles.ITIL));
        mimOnlyToken = token("u-mim", "mim@icc.com", "MIM Lead", "Network", "g-net",
                List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER));
        adminMimToken = token("u-mohit", "mohit@icc.com", "Mohit", Roles.GROUP_ADMINISTRATION_ICC, "g-adm",
                List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER, Roles.PROBLEM_MANAGER));
    }

    /** Exercises RBAC enforcement, validation, lifecycle operations, audit access, and internal sync APIs. */
    @Test
    void enforcesAuthRbacLifecycleAndInternalSyncEndpoints() throws Exception {
        mockMvc.perform(get("/api/major-incidents")).andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/major-incidents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/major-incidents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + mimOnlyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"incidentId\":\"\",\"summary\":\"\",\"impactSummary\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        SnMajorIncident declared = snMi("sn-mi-1", "INC0010", "MI-0001", "DECLARED");
        SnMajorIncident mitigating = snMi("sn-mi-1", "INC0010", "MI-0001", "MITIGATING");
        SnMajorIncident closed = snMi("sn-mi-1", "INC0010", "MI-0001", "CLOSED");

        // Conflict when incident is already a Major Incident
        when(incidentClient.get("INC0010")).thenReturn(new IncidentDto(
                "sn-mi-1", "INC0010", "Outage", 1, "IN_PROGRESS", "In Progress", "u1", "g1", "u2", "DECLARED", null));
        mockMvc.perform(post("/api/major-incidents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"incidentId\":\"INC0010\",\"summary\":\"Outage\",\"impactSummary\":\"All regions\"}"))
                .andExpect(status().isConflict());

        // Declare success
        when(incidentClient.get("INC0010")).thenReturn(new IncidentDto(
                "sn-mi-1", "INC0010", "Outage", 1, "IN_PROGRESS", "In Progress", "u1", "g1", "u2", null, null));
        when(snClient.patch(eq("sn-mi-1"), any())).thenReturn(declared);
        mockMvc.perform(post("/api/major-incidents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"incidentId\":\"INC0010\",\"summary\":\"Core failure\",\"impactSummary\":\"Region A\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.majorIncidentNumber").value("MI-0001"))
                .andExpect(jsonPath("$.allowedNextStatuses[0]").value("MITIGATING"));

        // List & Get detail + timeline
        when(snClient.query(anyString(), anyInt(), anyInt())).thenReturn(new PagedMajorIncidents(List.of(declared), 1));
        mockMvc.perform(get("/api/major-incidents?status=DECLARED")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + mimOnlyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].incidentNumber").value("INC0010"));

        mockMvc.perform(get("/api/major-incidents?status=PROPOSED")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + mimOnlyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

        when(snClient.fetch("MI-0001")).thenReturn(declared);
        when(snClient.fetchTimeline("sn-mi-1")).thenReturn(List.of(
                new SnTimelineEntry("t1", "UPDATE", "War room opened", "Mohit", "2026-12-01 09:05:00")));
        mockMvc.perform(get("/api/major-incidents/MI-0001")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + mimOnlyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeline[0].text").value("War room opened"));

        // Add timeline entry + Change status
        mockMvc.perform(post("/api/major-incidents/MI-0001/timeline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + mimOnlyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Traffic rerouted\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.text").value("Traffic rerouted"));

        when(snClient.patch(eq("sn-mi-1"), any())).thenReturn(mitigating);
        mockMvc.perform(patch("/api/major-incidents/MI-0001/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"MITIGATING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MITIGATING"));

        // Closed MI rejects timeline entry
        when(snClient.fetch("MI-0001")).thenReturn(closed);
        mockMvc.perform(post("/api/major-incidents/MI-0001/timeline")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Late update\"}"))
                .andExpect(status().isConflict());

        // ServiceNow workflow conflict propagated as 409
        when(snClient.fetch("MI-0001")).thenReturn(declared);
        when(snClient.patch(eq("sn-mi-1"), any())).thenThrow(new ConflictException("Cannot skip MITIGATING"));
        mockMvc.perform(patch("/api/major-incidents/MI-0001/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isConflict());

        // Audit requires Admin group
        mockMvc.perform(get("/api/major-incidents/audit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + mimOnlyToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/major-incidents/audit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken))
                .andExpect(status().isOk());

        // Internal endpoints
        mockMvc.perform(get("/internal/major-incidents/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(1));

        mockMvc.perform(get("/internal/major-incidents/MI-0001")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + mimOnlyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.majorIncidentNumber").value("MI-0001"));

        when(snClient.fetch("sn-mi-1")).thenReturn(declared);
        mockMvc.perform(post("/internal/major-incidents/sync/sn-mi-1?actorSysId=u-mohit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken))
                .andExpect(status().isOk());
    }

    /** Builds a {@link SnMajorIncident} test fixture with the given status. */
    private static SnMajorIncident snMi(String sysId, String incNum, String miNum, String status) {
        return new SnMajorIncident(sysId, incNum, miNum, "Core outage", "Region A impacted",
                "1", "In Progress", "u-mohit", "Mohit", status, "u-priya", "Priya",
                "2026-12-01 08:50:00", "Outage", "u-mohit", "Mohit", "2026-12-01 09:00:00",
                "", "", "2026-12-01 09:05:00");
    }

    /** Generates a signed HMAC JWT token with the specified user claims and roles. */
    private String token(String sysId, String email, String fullName, String group, String groupSysId, List<String> roles) {
        return Jwts.builder()
                .subject(sysId)
                .claim("email", email)
                .claim("fullName", fullName)
                .claim("group", group)
                .claim("groupSysId", groupSysId)
                .claim("groups", List.of(group))
                .claim("groupSysIds", List.of(groupSysId))
                .claim("roles", roles)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 300_000))
                .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
