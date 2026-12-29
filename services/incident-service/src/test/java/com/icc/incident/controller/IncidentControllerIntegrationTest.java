package com.icc.incident.controller;

import com.icc.common.jwt.Roles;
import com.icc.common.security.InternalServiceAuth;
import com.icc.incident.client.AssignmentClient;
import com.icc.incident.client.AssignmentClient.DirectoryResponse;
import com.icc.incident.client.MajorIncidentSyncClient;
import com.icc.incident.dto.CatalogItemResponse;
import com.icc.incident.dto.IncidentMetadataResponse;
import com.icc.incident.dto.IncidentMetadataResponse.ChoiceOption;
import com.icc.incident.dto.IncidentSubcategoriesResponse;
import com.icc.incident.servicenow.ServiceNowClient;
import com.icc.incident.servicenow.ServiceNowDtos.PagedRemoteIncidents;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowConnectionTestResponse;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowRemoteIncident;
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
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full MockMvc integration tests covering authentication, RBAC, validation, and workflows
 * across incident, catalog, internal, and ServiceNow endpoints.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IncidentControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${JWT_SECRET}")
    private String jwtSecret;

    @MockitoBean
    private ServiceNowClient serviceNowClient;

    @MockitoBean
    private AssignmentClient assignmentClient;

    @MockitoBean
    private MajorIncidentSyncClient majorIncidentSyncClient;

    private String employeeToken;
    private String priyaItilToken;
    private String adminMimToken;

    /** Initializes signed JWT tokens for test personas and stubs default ServiceNow metadata mocks. */
    @BeforeEach
    void setUp() {
        employeeToken = token("u-rohan", "rohan@icc.com", "Rohan", "Employee_ICC", "g-emp",
                List.of(Roles.SN_INCIDENT_READ, Roles.CATALOG));
        priyaItilToken = token("u-priya", "priya@icc.com", "Priya", "Service Desk", "g-sd",
                List.of(Roles.ITIL));
        adminMimToken = token("u-mohit", "mohit@icc.com", "Mohit", Roles.GROUP_ADMINISTRATION_ICC, "g-adm",
                List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER, Roles.PROBLEM_MANAGER));

        lenient().when(serviceNowClient.resolveCategoryValue(anyString())).thenAnswer(inv -> {
            String raw = inv.getArgument(0);
            return raw == null ? "inquiry" : raw.trim().toLowerCase();
        });
        lenient().when(serviceNowClient.fetchSubcategories(anyString())).thenReturn(
                new IncidentSubcategoriesResponse("network", false, List.of(new ChoiceOption("vpn", "VPN"))));
        lenient().when(assignmentClient.directory()).thenReturn(new DirectoryResponse(List.of(), List.of(), Instant.now()));
    }

    /** Exercises HTTP auth, input validation, incident lifecycle, catalog, webhook, and internal APIs end-to-end. */
    @Test
    void incidentsCatalogInternalAndServiceNowEndpointsEnforceAuthValidationAndWorkflows() throws Exception {
        ServiceNowRemoteIncident inc = remote("sn-10", "INC0010", "1", "3", "");
        ServiceNowRemoteIncident prog = remote("sn-10", "INC0010", "2", "1", "");
        ServiceNowRemoteIncident proposed = remote("sn-10", "INC0010", "2", "1", "PROPOSED");
        ServiceNowRemoteIncident declared = remote("sn-10", "INC0010", "2", "1", "DECLARED");

        // Unauthenticated blocked
        mockMvc.perform(get("/api/incidents")).andExpect(status().isUnauthorized());

        // Validation failure on create
        mockMvc.perform(post("/api/incidents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shortDescription\":\"\",\"description\":\"\",\"category\":\"network\",\"impact\":9,\"urgency\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // Create incident (201) + list + metadata + subcategories + summary
        when(serviceNowClient.createIncident(any())).thenReturn(inc);
        mockMvc.perform(post("/api/incidents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shortDescription\":\"VPN drops\",\"description\":\"Frequent drops\",\"category\":\"network\",\"subcategory\":\"vpn\",\"impact\":2,\"urgency\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.number").value("INC0010"));

        when(serviceNowClient.queryIncidents(anyString(), anyInt(), anyInt()))
                .thenReturn(new PagedRemoteIncidents(List.of(inc), 1));
        when(serviceNowClient.fetchIncidentMetadata()).thenReturn(new IncidentMetadataResponse(
                List.of(new ChoiceOption("network", "Network")), List.of(), List.of(), false));

        mockMvc.perform(get("/api/incidents?scope=mine").header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].number").value("INC0010"));
        mockMvc.perform(get("/api/incidents/metadata").header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/incidents/subcategories?category=network").header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/incidents/summary?scope=mine").header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk());

        // Audit requires Admin group
        mockMvc.perform(get("/api/incidents/audit").header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/incidents/audit").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken))
                .andExpect(status().isOk());

        // Patch / Accept / Comment / Reopen / Propose / Approve / Reject
        when(serviceNowClient.fetchIncident("INC0010")).thenReturn(prog);
        when(serviceNowClient.patchIncident(eq("sn-10"), any())).thenReturn(prog);
        mockMvc.perform(patch("/api/incidents/INC0010")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"impact\":1,\"urgency\":1}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/incidents/INC0010/comments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"COMMENT\",\"body\":\"Working on it\"}"))
                .andExpect(status().isCreated());

        when(serviceNowClient.patchIncident(eq("sn-10"), any())).thenReturn(proposed);
        mockMvc.perform(post("/api/incidents/INC0010/propose-major")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Regional outage\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.majorIncidentState").value("PROPOSED"));

        // Non-MIM forbidden on approve
        mockMvc.perform(post("/api/incidents/INC0010/major-proposal/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isForbidden());

        when(serviceNowClient.fetchIncident("INC0010")).thenReturn(proposed);
        when(serviceNowClient.patchIncident(eq("sn-10"), any())).thenReturn(declared);
        mockMvc.perform(post("/api/incidents/INC0010/major-proposal/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"Declared\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.majorIncidentState").value("DECLARED"));

        // Catalog endpoints (employee with catalog role allowed)
        when(serviceNowClient.listCatalogItems()).thenReturn(List.of(
                new CatalogItemResponse("cat-1", "VPN Access", "Request VPN", "network", "incident", "RECORD_PRODUCER")));
        mockMvc.perform(get("/api/catalog/items").header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("VPN Access"));

        mockMvc.perform(post("/api/catalog/items/missing-cat/request")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shortDescription\":\"Need VPN\",\"details\":\"Details\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/catalog/items/cat-1/request")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shortDescription\":\"Need VPN\",\"details\":\"Please enable\",\"subcategory\":\"vpn\"}"))
                .andExpect(status().isCreated());

        // ServiceNow admin/webhook endpoints
        when(serviceNowClient.testConnection()).thenReturn(
                new ServiceNowConnectionTestResponse(true, true, "https://mock", "Basic", 5, 1, "Mock OK"));
        mockMvc.perform(get("/api/incidents/servicenow/status").header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/incidents/servicenow/test").header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isOk());

        // Webhook with wrong secret rejected (403); valid secret succeeds (200)
        mockMvc.perform(post("/api/incidents/servicenow/webhook")
                        .header("X-ICC-Webhook-Secret", "wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sys_id\":\"sn-10\",\"number\":\"INC0010\"}"))
                .andExpect(status().isForbidden());

        when(serviceNowClient.fetchIncident("sn-10")).thenReturn(inc);
        mockMvc.perform(post("/api/incidents/servicenow/webhook")
                        .header("X-ICC-Webhook-Secret", "test-webhook-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sys_id\":\"sn-10\",\"number\":\"INC0010\"}"))
                .andExpect(status().isOk());

        // Internal endpoints require auth + proper role/internal key
        mockMvc.perform(get("/internal/incidents/stats")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/incidents/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken))
                .andExpect(status().isOk());
        mockMvc.perform(put("/internal/incidents/INC0010/major-incident-link")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken)
                        .header(InternalServiceAuth.HEADER, InternalServiceAuth.deriveKey(jwtSecret))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"majorIncidentState\":\"MITIGATING\",\"commanderSysId\":\"u-mohit\",\"impactSummary\":\"Updating\"}"))
                .andExpect(status().isNoContent());

        // Reopen state validation over HTTP (RESOLVED -> IN_PROGRESS vs IN_PROGRESS -> 409)
        when(serviceNowClient.fetchIncident("INC0010")).thenReturn(prog);
        mockMvc.perform(put("/api/incidents/INC0010/reopen")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Still failing\"}"))
                .andExpect(status().isConflict());

        // Remaining incident controller endpoints (accept, resolve, close, reassign, pull, detail, proposals, internal get)
        ServiceNowRemoteIncident resolved = remote("sn-10", "INC0010", "6", "1", "");
        mockMvc.perform(get("/api/incidents/INC0010").header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/incidents/INC0010/accept").header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isOk());
        when(serviceNowClient.resolveCloseCode("permanent")).thenReturn("Resolved Permanent");
        when(serviceNowClient.patchIncident(eq("sn-10"), any())).thenReturn(resolved);
        mockMvc.perform(post("/api/incidents/INC0010/resolve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionCode\":\"permanent\",\"resolutionNotes\":\"Fixed\"}"))
                .andExpect(status().isOk());
        when(serviceNowClient.fetchIncident("INC0010")).thenReturn(resolved);
        mockMvc.perform(post("/api/incidents/INC0010/close").header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/incidents/INC0010/reassign")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"groupSysId\":\"g-net\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/incidents/INC0010/pull").header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaItilToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/incidents/major-proposals").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/internal/incidents/INC0010").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminMimToken))
                .andExpect(status().isOk());
    }

    /** Builds a synthetic {@link ServiceNowRemoteIncident} fixture for MockMvc endpoint tests. */
    private static ServiceNowRemoteIncident remote(String sysId, String number, String state, String prio, String miState) {
        return new ServiceNowRemoteIncident(sysId, number, "Short", "Desc", state,
                ServiceNowClient.describeServiceNowState(state), "2", "2", prio, "Network", "network",
                "vpn", "VPN", "g-sd", "Service Desk", "u-priya", "Priya", "u-rohan", "Rohan",
                "", "", miState, miState.isBlank() ? "" : "MI-0001", "u-priya", "Priya",
                "", "Outage", "", "", "", "", "", "", number,
                "2026-12-01 08:00:00", "", "", "2026-12-01 09:00:00");
    }

    /** Generates a signed test JWT carrying the specified identity, group, and role claims. */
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
