package com.icc.common.audit;

import com.icc.common.jwt.JwtClaims;
import com.icc.common.page.PageResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    @Mock
    private AuditEventRepository repository;

    private AuditService service;

    /**
     * Initializes an {@link AuditService} with the mocked repository before each test.
     */
    @BeforeEach
    void setUp() {
        service = new AuditService(repository);
    }

    /**
     * Clears SLF4J MDC and Spring Security context after each test.
     */
    @AfterEach
    void clean() {
        MDC.clear();
        SecurityContextHolder.clearContext();
    }

    /**
     * Captures and returns the {@link AuditEvent} passed to {@code repository.save}.
     */
    private AuditEvent savedEvent() {
        ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    /**
     * Verifies recording with an explicit actor persists all event fields and the MDC correlation ID.
     */
    @Test
    void explicitActor_isSavedWithCorrelationId() {
        MDC.put("correlationId", "abc-123");

        service.record("e8eac64e83745f10f6f75529feaad35e", "LOGIN", "USER",
                "e8eac64e83745f10f6f75529feaad35e", "ok");

        AuditEvent event = savedEvent();
        assertEquals("e8eac64e83745f10f6f75529feaad35e", event.getActorSysId());
        assertEquals("LOGIN", event.getAction());
        assertEquals("USER", event.getEntityType());
        assertEquals("e8eac64e83745f10f6f75529feaad35e", event.getEntityRef());
        assertEquals("ok", event.getDetails());
        assertEquals("abc-123", event.getCorrelationId());
    }

    /**
     * Verifies recording without an explicit actor reads the user sys_id from {@link SecurityContextHolder}.
     */
    @Test
    void loggedInUser_isReadFromSecurityContext() {
        JwtClaims claims = new JwtClaims("87da864e83745f10f6f75529feaad396", "mohit.bali@icc.com", "Mohit Bali",
                "Administration_ICC", "fada864e83745f10f6f75529feaad357",
                List.of("Administration_ICC"), List.of("fada864e83745f10f6f75529feaad357"), List.of("itil"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(claims, null, List.of()));

        service.record("INCIDENT_CREATED", "INCIDENT", "INC0010014", "Created in ServiceNow");

        assertEquals("87da864e83745f10f6f75529feaad396", savedEvent().getActorSysId());
    }

    /**
     * Verifies recording without an authenticated user persists a {@code null} actor sys_id.
     */
    @Test
    void noLogin_actorIsNull() {
        service.record("SYSTEM_JOB", "INCIDENT", "INC0010001", "x");

        assertNull(savedEvent().getActorSysId());
    }

    /**
     * Verifies audit details longer than 500 characters are truncated before saving.
     */
    @Test
    void longDetails_areCutTo500Characters() {
        service.record("user-sys", "A", "B", "ref-1", "x".repeat(600));

        assertEquals(500, savedEvent().getDetails().length());
    }

    /**
     * Verifies {@code list} maps the repository page into a {@link PageResponse}.
     */
    @Test
    void list_mapsTheRepositoryPage() {
        AuditEvent event = new AuditEvent("user-sys", "LOGIN", "USER", "user-sys", "ok", "abc");
        when(repository.findAllByOrderByIdDesc(PageRequest.of(0, 2)))
                .thenReturn(new PageImpl<>(List.of(event), PageRequest.of(0, 2), 5));

        PageResponse<AuditEventResponse> response = service.list(0, 2);

        assertEquals(5, response.total());
        assertEquals(0, response.page());
        assertEquals("user-sys", response.items().get(0).actorSysId());
    }
}
