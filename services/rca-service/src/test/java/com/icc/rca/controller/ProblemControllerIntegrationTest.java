package com.icc.rca.controller;

import com.icc.common.error.ConflictException;
import com.icc.common.jwt.Roles;
import com.icc.rca.client.IncidentClient;
import com.icc.rca.client.IncidentClient.IncidentDto;
import com.icc.rca.client.MajorIncidentClient;
import com.icc.rca.client.MajorIncidentClient.MajorIncidentDto;
import com.icc.rca.dto.ProblemDetailResponse.LinkedIncidentSummary;
import com.icc.rca.dto.ProblemMetadataResponse;
import com.icc.rca.dto.ProblemResponse.StatusChoice;
import com.icc.rca.servicenow.ServiceNowProblemClient;
import com.icc.rca.servicenow.ServiceNowProblemClient.PagedProblems;
import com.icc.rca.servicenow.ServiceNowProblemClient.SnProblemJournalEntry;
import com.icc.rca.servicenow.ServiceNowProblemClient.SnProblemRecord;
import com.icc.rca.servicenow.ServiceNowProblemClient.SnProblemTaskRecord;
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
import java.time.LocalDate;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Integration tests for Problem, RCA, corrective action, webhook, and internal stats endpoints. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProblemControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${JWT_SECRET}")
    private String jwtSecret;

    @MockitoBean
    private ServiceNowProblemClient snClient;

    @MockitoBean
    private IncidentClient incidentClient;

    @MockitoBean
    private MajorIncidentClient majorIncidentClient;

    private String employeeToken;
    private String itilToken;
    private String pmAdminToken;

    /** Initializes JWT tokens for employee, ITIL, and Problem Manager roles and stubs metadata. */
    @BeforeEach
    void setUp() {
        employeeToken = token("u-rohan", "rohan@icc.com", "Rohan", "Employee_ICC", "g-emp",
                List.of(Roles.SN_INCIDENT_READ));
        itilToken = token("u-priya", "priya@icc.com", "Priya", "Service Desk", "g-sd",
                List.of(Roles.ITIL));
        pmAdminToken = token("u-mohit", "mohit@icc.com", "Mohit", Roles.GROUP_ADMINISTRATION_ICC, "g-adm",
                List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER, Roles.PROBLEM_MANAGER));

        when(snClient.metadata()).thenReturn(new ProblemMetadataResponse(
                List.of(new StatusChoice("101", "New"), new StatusChoice("103", "Root Cause Analysis"),
                        new StatusChoice("106", "Resolved"), new StatusChoice("107", "Closed")),
                List.of(new StatusChoice("151", "New"), new StatusChoice("157", "Closed")),
                List.of(new StatusChoice("Network", "Network"))));
    }

    /** Exercises RBAC enforcement, validation, Problem/RCA lifecycle, actions, webhook, audit, and stats APIs. */
    @Test
    void enforcesRbacValidationRcaLifecycleCorrectiveActionsAndInternalStats() throws Exception {
        mockMvc.perform(get("/api/problems")).andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/problems")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isForbidden());

        // ITIL can read & comment, cannot create/save RCA/change status
        mockMvc.perform(post("/api/problems")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Core BGP Flap\",\"description\":\"Root cause\",\"incidentIds\":[\"INC001\"]}"))
                .andExpect(status().isForbidden());

        SnProblemRecord prbNew = problem("sn-prb-1", "PRB0010", "101", "New");
        SnProblemRecord prbRca = problem("sn-prb-1", "PRB0010", "103", "Root Cause Analysis");
        SnProblemRecord prbClosed = problem("sn-prb-1", "PRB0010", "107", "Closed");

        // Create problem by Problem Manager
        when(incidentClient.get("INC001")).thenReturn(new IncidentDto(
                "sn-inc-1", "INC001", "Switch down", 1, "IN_PROGRESS", "In Progress", "u1", "g1", "u2", "DECLARED", null));
        when(majorIncidentClient.get("MI-0001")).thenReturn(new MajorIncidentDto(
                "sn-inc-1", "INC001", "MI-0001", "Outage", "DECLARED"));
        when(snClient.createProblem(any())).thenReturn(prbNew);

        mockMvc.perform(post("/api/problems")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + pmAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Core BGP Flap\",\"description\":\"Detailed problem\",\"incidentIds\":[\"INC001\"],\"majorIncidentId\":\"MI-0001\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.number").value("PRB0010"))
                .andExpect(jsonPath("$.majorIncidentNumber").value("MI-0001"));

        // List + Get detail + Metadata
        when(snClient.queryProblems(anyString(), anyInt(), anyInt())).thenReturn(new PagedProblems(List.of(prbNew), 1));
        mockMvc.perform(get("/api/problems").header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].number").value("PRB0010"));

        mockMvc.perform(get("/api/problems/metadata").header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken))
                .andExpect(status().isOk());

        when(snClient.fetchProblem("PRB0010")).thenReturn(prbNew);
        when(snClient.fetchLinkedIncidents("sn-prb-1", "sn-inc-1")).thenReturn(List.of(
                new LinkedIncidentSummary("sn-inc-1", "INC001", "Switch down", "In Progress", "DECLARED", "MI-0001")));
        when(snClient.fetchTasksForProblem("sn-prb-1")).thenReturn(List.of(
                new SnProblemTaskRecord("t1", "PTASK1", "sn-prb-1", "Patch BGP", "u-priya", "Priya", "2026-12-20", "151", "New")));
        when(snClient.fetchComments("sn-prb-1")).thenReturn(List.of(
                new SnProblemJournalEntry("c1", "COMMENT", "Investigating", "Mohit", "2026-12-01 10:00:00")));

        mockMvc.perform(get("/api/problems/PRB0010").header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidents[0].number").value("INC001"))
                .andExpect(jsonPath("$.actions[0].number").value("PTASK1"));

        // ITIL can add comment and add action (future due date); past due date -> 400 validation
        mockMvc.perform(post("/api/problems/PRB0010/comments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Logs attached\",\"type\":\"WORK_NOTE\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/problems/PRB0010/actions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Bad past action\",\"ownerSysId\":\"u-priya\",\"dueDate\":\"2020-01-01\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        when(snClient.createTask(any())).thenReturn(
                new SnProblemTaskRecord("t2", "PTASK2", "sn-prb-1", "Upgrade firmware", "u-priya", "Priya",
                        LocalDate.now().plusDays(3).toString(), "151", "New"));
        mockMvc.perform(post("/api/problems/PRB0010/actions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Upgrade firmware\",\"ownerSysId\":\"u-priya\",\"dueDate\":\"" + LocalDate.now().plusDays(3) + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.number").value("PTASK2"));

        // RCA save & Action transition & Problem status transition (PM only)
        when(snClient.patchProblem(eq("sn-prb-1"), any())).thenReturn(prbRca);
        mockMvc.perform(put("/api/problems/PRB0010/rca")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + pmAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rootCause\":\"Faulty optic\",\"rootCauseCategory\":\"Network\",\"workaround\":\"Failover path\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Root Cause Analysis"));

        when(snClient.transitionTask(eq("t2"), eq("157"), anyString())).thenReturn(
                new SnProblemTaskRecord("t2", "PTASK2", "sn-prb-1", "Upgrade firmware", "u-priya", "Priya",
                        LocalDate.now().plusDays(3).toString(), "157", "Closed"));
        mockMvc.perform(patch("/api/problems/PRB0010/actions/t2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + pmAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Closed"));

        when(snClient.transitionProblem(eq("sn-prb-1"), eq("107"), eq("u-mohit"), anyString()))
                .thenThrow(new ConflictException("Cannot close Problem while Problem Tasks are open"));
        mockMvc.perform(patch("/api/problems/PRB0010/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + pmAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isConflict());

        // Closed Problem blocks RCA edits
        when(snClient.fetchProblem("PRB0010")).thenReturn(prbClosed);
        mockMvc.perform(put("/api/problems/PRB0010/rca")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + pmAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rootCause\":\"Late edit\",\"rootCauseCategory\":\"Network\"}"))
                .andExpect(status().isConflict());

        // Webhook & Audit & Internal Stats
        when(snClient.fetchProblem("sn-prb-1")).thenReturn(prbRca);
        mockMvc.perform(post("/api/problems/servicenow/webhook")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + pmAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sys_id\":\"sn-prb-1\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/problems/audit").header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/problems/audit").header(HttpHeaders.AUTHORIZATION, "Bearer " + pmAdminToken))
                .andExpect(status().isOk());

        when(snClient.countOpenTasks()).thenReturn(2L);
        mockMvc.perform(get("/internal/problems/stats").header(HttpHeaders.AUTHORIZATION, "Bearer " + pmAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openActions").value(2));
    }

    /** Builds a {@link SnProblemRecord} test fixture with the specified state code and label. */
    private static SnProblemRecord problem(String sysId, String num, String stateCode, String stateLabel) {
        return new SnProblemRecord(sysId, num, "Core BGP Flap", "Desc", stateCode, stateLabel,
                "Faulty optic", "Replace optic", "Failover", "Network", "sn-inc-1", "INC001", "MI-0001",
                true, "u-mohit", "Mohit", "2026-12-01 09:00:00", "2026-12-01 09:10:00", "");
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
