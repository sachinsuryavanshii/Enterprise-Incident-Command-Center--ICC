package com.icc.common;

import com.icc.common.audit.AuditConfig;
import com.icc.common.audit.AuditEvent;
import com.icc.common.audit.AuditEventRepository;
import com.icc.common.audit.AuditService;
import com.icc.common.config.CommonConfig;
import com.icc.common.correlation.CorrelationIds;
import com.icc.common.error.BadRequestException;
import com.icc.common.error.ConflictException;
import com.icc.common.error.ForbiddenException;
import com.icc.common.error.NotFoundException;
import com.icc.common.jwt.JwtClaims;
import com.icc.common.jwt.Roles;
import com.icc.common.security.InternalServiceAuth;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        classes = CommonSecurityAndConfigTest.TestApp.class,
        properties = {
                "JWT_SECRET=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "icc.security.public-paths=/api/public,/actuator/health"
        }
)
@AutoConfigureMockMvc
class CommonSecurityAndConfigTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuditService auditService;

    @SpringBootApplication(exclude = {DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class})
    @Import({CommonConfig.class, AuditConfig.class})
    static class TestApp {
        /**
         * Provides a mocked {@link AuditEventRepository} so {@link AuditConfig} initializes without a database.
         */
        @Bean
        AuditEventRepository auditEventRepository() {
            return Mockito.mock(AuditEventRepository.class);
        }

        @RestController
        static class ProbeController {
            /**
             * Exposes an open probe endpoint reporting correlation ID header visibility.
             */
            @GetMapping("/api/public")
            Map<String, Object> publicEndpoint(HttpServletRequest req) {
                List<String> names = Collections.list(req.getHeaderNames());
                List<String> cidValues = Collections.list(req.getHeaders(CorrelationIds.HEADER));
                return Map.of(
                        "ok", true,
                        "cidHeaderCount", cidValues.size(),
                        "hasCidInNames", names.stream().anyMatch(n -> n.equalsIgnoreCase(CorrelationIds.HEADER))
                );
            }

            /**
             * Exposes an endpoint restricted to users holding the {@code itil} role.
             */
            @GetMapping("/api/protected")
            @PreAuthorize("hasRole('itil')")
            Map<String, String> protectedEndpoint() {
                return Map.of("status", "ok");
            }

            /**
             * Exposes an internal endpoint used to test internal service key authentication.
             */
            @GetMapping("/internal/ping")
            Map<String, String> internalPing() {
                return Map.of("internal", "pong");
            }

            /**
             * Exposes an endpoint restricted to members of {@code Administration_ICC}.
             */
            @GetMapping("/api/admin-only")
            @PreAuthorize("hasAuthority('GROUP_Administration_ICC')")
            Map<String, String> adminEndpoint() {
                return Map.of("status", "admin");
            }

            /**
             * Accepts an integer query parameter to test missing or mistyped parameter handling.
             */
            @GetMapping("/api/bad-param")
            Map<String, Integer> badParam(@RequestParam int page) {
                return Map.of("page", page);
            }

            /**
             * Echoes a JSON request body to test malformed JSON request handling.
             */
            @PostMapping("/api/json-body")
            Map<String, String> jsonBody(@RequestBody Map<String, String> body) {
                return body;
            }

            /**
             * Throws a {@link BadRequestException} to test HTTP 400 error mapping.
             */
            @GetMapping("/api/ex/bad")
            void throwBad() {
                throw new BadRequestException("bad request detail");
            }

            /**
             * Throws a {@link ConflictException} to test HTTP 409 error mapping.
             */
            @GetMapping("/api/ex/conflict")
            void throwConflict() {
                throw new ConflictException("conflict detail");
            }

            /**
             * Throws a {@link ForbiddenException} to test HTTP 403 error mapping.
             */
            @GetMapping("/api/ex/forbidden")
            void throwForbidden() {
                throw new ForbiddenException("forbidden detail");
            }

            /**
             * Throws a {@link NotFoundException} to test HTTP 404 error mapping.
             */
            @GetMapping("/api/ex/notfound")
            void throwNotFound() {
                throw new NotFoundException("Incident", "INC0001");
            }

            /**
             * Throws a 503 {@link HttpServerErrorException} to test service unavailable mapping.
             */
            @GetMapping("/api/ex/503")
            void throw503() {
                throw HttpServerErrorException.create(
                        HttpStatus.SERVICE_UNAVAILABLE, "Unavailable", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
            }

            /**
             * Throws a 500 {@link HttpServerErrorException} to test internal error mapping.
             */
            @GetMapping("/api/ex/500")
            void throw500() {
                throw HttpServerErrorException.create(
                        HttpStatus.INTERNAL_SERVER_ERROR, "Downstream 500", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
            }

            /**
             * Throws a {@link ResourceAccessException} to test downstream connection failure mapping.
             */
            @GetMapping("/api/ex/conn")
            void throwConn() {
                throw new ResourceAccessException("Connection refused");
            }

            /**
             * Throws an {@link IllegalStateException} to test generic 500 runtime exception handling.
             */
            @GetMapping("/api/ex/runtime")
            void throwRuntime() {
                throw new IllegalStateException("Unexpected failure");
            }
        }
    }

    /**
     * Verifies public endpoints generate a correlation ID and expose it on both wrapped request and response headers.
     */
    @Test
    void publicEndpointGeneratesCorrelationIdAndExposesWrappedHeaders() throws Exception {
        mockMvc.perform(get("/api/public"))
                .andExpect(status().isOk())
                .andExpect(header().exists(CorrelationIds.HEADER))
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.cidHeaderCount").value(1))
                .andExpect(jsonPath("$.hasCidInNames").value(true));
    }

    /**
     * Verifies protected endpoints return JSON 401 when unauthenticated and 403 when lacking required roles.
     */
    @Test
    void protectedEndpointRejectsUnauthenticatedAndForbiddenRequestsWithJsonErrors() throws Exception {
        mockMvc.perform(get("/api/protected"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        String employeeToken = createToken("u-emp", "rohan@icc.com", List.of("Employee_ICC"), List.of("sn_incident_read"));
        mockMvc.perform(get("/api/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    /**
     * Verifies Bearer JWT authentication on protected endpoints and internal service key auth on {@code /internal/} routes.
     */
    @Test
    void internalServiceAuthAndJwtTokensWorkOnSecurityFilterChain() throws Exception {
        String itilToken = createToken("u-itil", "priya@icc.com", List.of("Service Desk"), List.of("itil"));
        mockMvc.perform(get("/api/protected")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));

        String internalKey = InternalServiceAuth.deriveKey(SECRET);
        mockMvc.perform(get("/api/protected")
                        .header(InternalServiceAuth.HEADER, internalKey))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/ping")
                        .header(InternalServiceAuth.HEADER, internalKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.internal").value("pong"));

        mockMvc.perform(get("/internal/ping")
                        .header(InternalServiceAuth.HEADER, "wrong-key"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/ex/bad")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + itilToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    /**
     * Verifies {@link com.icc.common.web.GlobalExceptionHandler} maps application, validation, downstream, and missing-resource exceptions.
     */
    @Test
    void globalExceptionHandlerMapsValidationDownstreamAndNotFoundErrors() throws Exception {
        String token = createToken("u-admin", "mohit@icc.com",
                List.of(Roles.GROUP_ADMINISTRATION_ICC), List.of("itil", "major_incident_manager", "problem_manager"));

        mockMvc.perform(get("/api/ex/conflict").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(get("/api/ex/forbidden").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/ex/notfound").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Incident INC0001 not found"));

        mockMvc.perform(get("/api/ex/503").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        mockMvc.perform(get("/api/ex/500").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

        mockMvc.perform(get("/api/ex/conn").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        mockMvc.perform(get("/api/ex/runtime").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isInternalServerError());

        mockMvc.perform(get("/api/bad-param?page=abc").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/bad-param").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/json-body")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/does-not-exist").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    /**
     * Verifies {@link JwtClaims} role and group helpers, {@link InternalServiceAuth} key operations, and {@link AuditEvent} defaults.
     */
    @Test
    void jwtClaimsHelpersAndInternalServiceAuthAndAuditEventWorkAsExpected() {
        assertThat(InternalServiceAuth.deriveKey(null)).isEmpty();
        assertThat(InternalServiceAuth.deriveKey("   ")).isEmpty();
        assertThat(InternalServiceAuth.matches(null, "abc")).isFalse();
        assertThat(InternalServiceAuth.matches("abc", "   ")).isFalse();
        assertThat(InternalServiceAuth.matches("abc", "def")).isFalse();
        assertThat(InternalServiceAuth.matches("abc", "abc")).isTrue();

        JwtClaims adminByRoles = new JwtClaims("u1", "a@icc.com", "Admin",
                "Service Desk", "g1", null, null,
                List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER, Roles.PROBLEM_MANAGER));
        assertThat(adminByRoles.userId()).isEqualTo("u1");
        assertThat(adminByRoles.username()).isEqualTo("a@icc.com");
        assertThat(adminByRoles.isAdmin()).isTrue();
        assertThat(adminByRoles.isItilEngineer()).isFalse();
        assertThat(adminByRoles.isEmployee()).isFalse();
        assertThat(adminByRoles.hasAnyRole((String[]) null)).isFalse();
        assertThat(adminByRoles.hasAnyRole("missing", Roles.ITIL)).isTrue();
        assertThat(adminByRoles.belongsToGroup("g1")).isTrue();
        assertThat(adminByRoles.belongsToGroup("Service Desk")).isTrue();
        assertThat(adminByRoles.belongsToGroup("")).isFalse();
        assertThat(adminByRoles.inGroup(null)).isFalse();

        JwtClaims employee = new JwtClaims("u2", "e@icc.com", "Emp",
                null, null, List.of("Employee_ICC"), List.of("g-emp"), List.of("sn_incident_read"));
        assertThat(employee.isEmployee()).isTrue();
        assertThat(employee.isAdmin()).isFalse();
        assertThat(employee.belongsToGroupSysId("g-emp")).isTrue();

        assertThat(auditService).isNotNull();
        AuditEvent event = new AuditEvent("u1", "ACT", "INCIDENT", "INC1", "details", "cid-1");
        assertThat(event.getId()).isNull();
        assertThat(event.getCreatedAt()).isNull();
    }

    /**
     * Builds a signed test JWT carrying the given user sys_id, email, groups, and roles.
     */
    private static String createToken(String sysId, String email, List<String> groups, List<String> roles) {
        return Jwts.builder()
                .subject(sysId)
                .claim("email", email)
                .claim("groups", groups)
                .claim("groupSysIds", List.of("g-" + sysId))
                .claim("roles", roles)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 300_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
