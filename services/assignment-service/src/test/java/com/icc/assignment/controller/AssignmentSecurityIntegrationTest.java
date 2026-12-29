package com.icc.assignment.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.icc.common.security.InternalServiceAuth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AssignmentSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${JWT_SECRET}")
    private String jwtSecret;

    /** Verifies validation, login, user/team/preferences APIs, admin RBAC, internal auth, and health checks end-to-end. */
    @Test
    void fullAuthPreferencesAdminAndInternalEndpointsEnforceRbacAndValidation() throws Exception {
        // 1. Validation & bad credentials on public login endpoint
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"priya.nair@icc.com\",\"password\":\"wrongpass\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        // 2. ITIL user login & profile/team/preferences workflow
        String priyaBody = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"priya.nair@icc.com\",\"password\":\"iccDemo@2026\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.user.group").value("Service Desk"))
                .andReturn().getResponse().getContentAsString();
        String priyaJwt = objectMapper.readTree(priyaBody).path("token").asText();

        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("priya.nair@icc.com"));

        mockMvc.perform(get("/api/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email").isNotEmpty());

        mockMvc.perform(get("/api/teams")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").isNotEmpty());

        mockMvc.perform(put("/api/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"defaultDashboard\":\"team\",\"refreshIntervalSeconds\":2,\"compactMode\":true}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"defaultDashboard\":\"team\",\"refreshIntervalSeconds\":20,\"compactMode\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultDashboard").value("team"))
                .andExpect(jsonPath("$.refreshIntervalSeconds").value(20));

        mockMvc.perform(get("/api/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compactMode").value(true));

        // 3. Non-admin forbidden on /api/admin/** and /api/assignment/audit
        mockMvc.perform(get("/api/admin/compliance")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaJwt))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/assignment/audit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + priyaJwt))
                .andExpect(status().isForbidden());

        // 4. Admin login & /api/admin/** + /api/assignment/audit + /internal/** + /actuator/health
        String adminBody = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"mohit.bali@icc.com\",\"password\":\"iccDemo@2026\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String adminJwt = objectMapper.readTree(adminBody).path("token").asText();

        mockMvc.perform(get("/api/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].groupCompliant").value(true));

        mockMvc.perform(get("/api/admin/groups").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/roles").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/compliance").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compliant").value(true));

        mockMvc.perform(get("/api/assignment/audit").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        mockMvc.perform(get("/internal/assignment/directory"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/assignment/directory")
                        .header(InternalServiceAuth.HEADER, InternalServiceAuth.deriveKey(jwtSecret)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.users").isArray())
                .andExpect(jsonPath("$.groups").isArray());

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
}
