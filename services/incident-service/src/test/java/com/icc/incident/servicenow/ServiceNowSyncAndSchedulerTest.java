package com.icc.incident.servicenow;

import com.icc.common.audit.AuditService;
import com.icc.incident.entity.IncidentSyncMapping;
import com.icc.incident.entity.SyncCursor;
import com.icc.incident.entity.SyncErrorLog;
import com.icc.incident.repository.IncidentSyncMappingRepository;
import com.icc.incident.repository.SyncCursorRepository;
import com.icc.incident.repository.SyncErrorLogRepository;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowRemoteIncident;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowSyncCycleResponse;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowWebhookPayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ServiceNowSyncService} and {@link ServiceNowSyncScheduler} covering
 * failure logging, retry replay, webhook echo suppression, cursor advancement, and scheduler guards.
 */
@ExtendWith(MockitoExtension.class)
class ServiceNowSyncAndSchedulerTest {

    @Mock
    private ServiceNowClient client;
    @Mock
    private AuditService auditService;
    @Mock
    private IncidentSyncMappingRepository mappingRepository;
    @Mock
    private SyncCursorRepository cursorRepository;
    @Mock
    private SyncErrorLogRepository errorLogRepository;

    private ServiceNowProperties properties;
    private ServiceNowSyncService syncService;

    /** Configures live-mode properties and initializes {@link ServiceNowSyncService} with mocked repositories. */
    @BeforeEach
    void setUp() {
        properties = new ServiceNowProperties();
        properties.setEnabled(true);
        properties.setMockMode(false);
        properties.setSchedulerEnabled(true);
        properties.setMaxRetries(3);
        syncService = new ServiceNowSyncService(
                properties, client, auditService, mappingRepository, cursorRepository, errorLogRepository);
        lenient().when(mappingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    /** Verifies failure recording updates mappings, logs errors, and retries both create and patch payloads. */
    @Test
    void recordSyncFailureUpdatesMappingCreatesErrorLogAndRetriesBothCreateAndPatch() {
        IncidentSyncMapping mapping = new IncidentSyncMapping(
                "INC001001", "sn-1", "SYNCED", "icc", LocalDateTime.now(), "2026-12-01 10:00:00", "cid-1");
        when(mappingRepository.findBySnSysId("sn-1")).thenReturn(Optional.of(mapping));

        syncService.recordSyncFailure("INC001001", "sn-1", "UPDATE",
                Map.of("state", "2"), new RuntimeException("ServiceNow 503"), "u-priya");

        assertThat(mapping.getSyncStatus()).isEqualTo(ServiceNowSyncService.SYNC_FAILED);
        assertThat(mapping.getSyncRetryCount()).isEqualTo(1);
        assertThat(mapping.getSyncError()).contains("ServiceNow 503");
        verify(errorLogRepository).save(any(SyncErrorLog.class));
        verify(auditService).record("u-priya", "SERVICENOW_SYNC_FAILED", "INCIDENT", "INC001001", "ServiceNow 503");

        SyncErrorLog createRetry = new SyncErrorLog("INCIDENT", "INC-NEW", null, "CREATE",
                "{\"short_description\":\"Outage\"}", "timeout");
        SyncErrorLog patchRetryFail = new SyncErrorLog("INCIDENT", "INC001001", "sn-1", "UPDATE",
                "{\"state\":\"2\"}", "timeout");
        SyncErrorLog emptyPayload = new SyncErrorLog("INCIDENT", "INC001002", "sn-2", "UPDATE", "", "empty");

        when(errorLogRepository.findByResolvedFalseAndRetryCountLessThanOrderByIdAsc(3))
                .thenReturn(List.of(createRetry, patchRetryFail, emptyPayload));
        when(client.createIncident(any())).thenReturn(remote("sn-created", "INC0099", "2026-12-01 10:10:00"));
        when(client.patchIncident(anyString(), any())).thenThrow(new RuntimeException("Still failing"));

        int retried = syncService.retryFailedSyncs();
        assertThat(retried).isEqualTo(1);
        assertThat(createRetry.isResolved()).isTrue();
        assertThat(emptyPayload.isResolved()).isTrue();
        assertThat(patchRetryFail.isResolved()).isFalse();
        assertThat(patchRetryFail.getRetryCount()).isEqualTo(1);
    }

    /** Verifies webhook input validation and suppression of outbound ICC echo events. */
    @Test
    void processWebhookValidatesPayloadAndIgnoresOutboundEcho() {
        assertThatThrownBy(() -> syncService.processWebhook(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> syncService.processWebhook(new ServiceNowWebhookPayload(
                null, " ", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);

        ServiceNowRemoteIncident remote = remote("sn-echo", "INC0010555", "2026-12-01 11:00:00");
        IncidentSyncMapping echoMapping = new IncidentSyncMapping(
                "INC0010555", "sn-echo", "SYNCED", "icc", LocalDateTime.now(), "2026-12-01 11:00:00", null);
        when(client.fetchIncident("sn-echo")).thenReturn(remote);
        when(mappingRepository.findBySnSysId("sn-echo")).thenReturn(Optional.of(echoMapping));

        syncService.processWebhook(new ServiceNowWebhookPayload(
                "sn-echo", "INC0010555", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null));

        verify(auditService, never()).record(any(), anyString(), anyString(), anyString(), anyString());
    }

    /** Verifies polling cursor advancement and scheduler handling of exceptions and mock-mode gating. */
    @Test
    void pollUpdatesAdvancesCursorAndSchedulerGuardsMockDisabledAndErrors() {
        SyncCursor cursor = new SyncCursor("incident_sys_updated_on", "2026-12-01 09:00:00");
        when(cursorRepository.findById("incident_sys_updated_on")).thenReturn(Optional.of(cursor));
        when(client.fetchUpdatedIncidentsSince("2026-12-01 09:00:00", 50)).thenReturn(List.of(
                remote("sn-echo", "INC1", "2026-12-01 09:05:00"),
                remote("sn-new", "INC2", "2026-12-01 09:10:00")));

        IncidentSyncMapping echoMapping = new IncidentSyncMapping(
                "INC1", "sn-echo", "SYNCED", "icc", LocalDateTime.now(), "2026-12-01 09:05:00", null);
        when(mappingRepository.findBySnSysId("sn-echo")).thenReturn(Optional.of(echoMapping));
        when(mappingRepository.findBySnSysId("sn-new")).thenReturn(Optional.empty());
        when(errorLogRepository.findByResolvedFalseAndRetryCountLessThanOrderByIdAsc(anyInt())).thenReturn(List.of());

        ServiceNowSyncCycleResponse cycle = syncService.pollUpdatesAndRetry();
        assertThat(cycle.polledCount()).isEqualTo(2);
        assertThat(cycle.createdCount()).isEqualTo(1);
        assertThat(cycle.updatedCount()).isEqualTo(0);
        assertThat(cursor.getCursorValue()).isEqualTo("2026-12-01 09:10:00");

        // Scheduler unit checks
        ServiceNowSyncService mockSyncSvc = org.mockito.Mockito.mock(ServiceNowSyncService.class);
        ServiceNowSyncScheduler scheduler = new ServiceNowSyncScheduler(properties, mockSyncSvc);
        when(mockSyncSvc.pollUpdatesAndRetry()).thenReturn(cycle);
        when(mockSyncSvc.retryFailedSyncs()).thenReturn(2);

        scheduler.pollChanges();
        scheduler.retryFailed();
        verify(mockSyncSvc).pollUpdatesAndRetry();
        verify(mockSyncSvc).retryFailedSyncs();

        // Scheduler exception does not escape
        when(mockSyncSvc.pollUpdatesAndRetry()).thenThrow(new RuntimeException("Network down"));
        scheduler.pollChanges();

        // Scheduler disabled in mock mode
        properties.setMockMode(true);
        scheduler.pollChanges();
        scheduler.retryFailed();
    }

    /** Builds a synthetic {@link ServiceNowRemoteIncident} fixture with the given {@code updatedOn} timestamp. */
    private static ServiceNowRemoteIncident remote(String sysId, String number, String updatedOn) {
        return new ServiceNowRemoteIncident(sysId, number, "Short", "Desc", "2", "In Progress",
                "2", "2", "3", "Network", "network", "vpn", "VPN", "g-net", "Network",
                "u1", "Sai", "u2", "Priya", "", "", "", "", "", "", "", "", "", "", "", "",
                "", "", number, "2026-12-01 08:00:00", "", "", updatedOn);
    }
}
