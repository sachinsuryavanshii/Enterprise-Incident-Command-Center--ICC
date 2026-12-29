package com.icc.incident.service;

import com.icc.common.audit.AuditService;
import com.icc.common.error.BadRequestException;
import com.icc.common.error.ConflictException;
import com.icc.common.error.ForbiddenException;
import com.icc.common.error.NotFoundException;
import com.icc.common.jwt.JwtClaims;
import com.icc.common.jwt.Roles;
import com.icc.incident.client.AssignmentClient;
import com.icc.incident.client.AssignmentClient.DirectoryResponse;
import com.icc.incident.client.AssignmentClient.DirectoryUserDto;
import com.icc.incident.client.MajorIncidentSyncClient;
import com.icc.incident.dto.AddCommentRequest;
import com.icc.incident.dto.ApproveMajorProposalRequest;
import com.icc.incident.dto.CreateIncidentRequest;
import com.icc.incident.dto.IncidentDetailResponse;
import com.icc.incident.dto.IncidentMetadataResponse.ChoiceOption;
import com.icc.incident.dto.IncidentResponse;
import com.icc.incident.dto.IncidentSubcategoriesResponse;
import com.icc.incident.dto.MajorIncidentLinkRequest;
import com.icc.incident.dto.ProposeMajorIncidentRequest;
import com.icc.incident.dto.ReopenRequest;
import com.icc.incident.dto.ResolveRequest;
import com.icc.incident.dto.RejectMajorProposalRequest;
import com.icc.incident.dto.UpdateIncidentRequest;
import com.icc.incident.entity.CommentType;
import com.icc.incident.entity.IncidentSyncMapping;
import com.icc.incident.repository.IncidentSyncMappingRepository;
import com.icc.incident.servicenow.ServiceNowClient;
import com.icc.incident.servicenow.ServiceNowDtos.PagedRemoteIncidents;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowJournalEntry;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowRemoteIncident;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowSlaRecord;
import com.icc.incident.servicenow.ServiceNowSyncService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.ResourceAccessException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Extended unit tests for {@link IncidentService} covering subcategory validation,
 * employee work-note filtering, sync failure logging, full lifecycle transitions, and Major Incident proposals.
 */
@ExtendWith(MockitoExtension.class)
class IncidentServiceExtendedTest {

    @Mock
    private ServiceNowClient client;
    @Mock
    private ServiceNowSyncService syncService;
    @Mock
    private IncidentSyncMappingRepository mappingRepository;
    @Mock
    private AssignmentClient assignmentClient;
    @Mock
    private MajorIncidentSyncClient majorIncidentSyncClient;
    @Mock
    private AuditService auditService;

    private IncidentService service;

    private final JwtClaims employee = new JwtClaims("u-rohan", "rohan@icc.com", "Rohan Mehta",
            "Employee_ICC", "g-emp", List.of("Employee_ICC"), List.of("g-emp"),
            List.of(Roles.SN_INCIDENT_READ, Roles.CATALOG));
    private final JwtClaims priya = new JwtClaims("u-priya", "priya@icc.com", "Priya Nair",
            "Service Desk", "g-sd", List.of("Service Desk"), List.of("g-sd"), List.of(Roles.ITIL));
    private final JwtClaims saiOtherGroup = new JwtClaims("u-sai", "sai@icc.com", "Sai Vivek",
            "Network", "g-net", List.of("Network"), List.of("g-net"), List.of(Roles.ITIL));
    private final JwtClaims adminMim = new JwtClaims("u-mohit", "mohit@icc.com", "Mohit Bali",
            Roles.GROUP_ADMINISTRATION_ICC, "g-adm", List.of(Roles.GROUP_ADMINISTRATION_ICC), List.of("g-adm"),
            List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER, Roles.PROBLEM_MANAGER));

    /** Initializes {@link IncidentService} with mocked dependencies and default sync-mapping stubbing. */
    @BeforeEach
    void setUp() {
        service = new IncidentService(
                client, syncService, mappingRepository, assignmentClient, majorIncidentSyncClient, auditService);
        lenient().when(syncService.recordSynced(any(), any(), any(), any())).thenAnswer(inv -> {
            ServiceNowRemoteIncident r = inv.getArgument(0);
            return new IncidentSyncMapping(r.number(), r.sysId(), "SYNCED", inv.getArgument(1),
                    LocalDateTime.now(), r.updatedOn(), "cid-1");
        });
    }

    /** Verifies mandatory/valid subcategory rules on creation and role scope limits on listing. */
    @Test
    void enforcesSubcategoryRulesAndRbacOnCreateAndList() {
        when(client.resolveCategoryValue("Network")).thenReturn("network");
        when(client.fetchSubcategories("network")).thenReturn(
                new IncidentSubcategoriesResponse("network", true, List.of(new ChoiceOption("vpn", "VPN"))));

        // Required subcategory missing -> BadRequestException
        assertThatThrownBy(() -> service.create(
                new CreateIncidentRequest("VPN issue", "Cannot connect", "Network", "", 2, 2), employee))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Subcategory is required");

        // Invalid subcategory value -> BadRequestException
        assertThatThrownBy(() -> service.create(
                new CreateIncidentRequest("VPN issue", "Cannot connect", "Network", "bogus", 2, 2), employee))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Invalid subcategory");

        // User without itil/catalog -> Forbidden
        JwtClaims readOnly = new JwtClaims("u-ro", "ro@icc.com", "RO",
                "Employee_ICC", "g-emp", List.of("Employee_ICC"), List.of("g-emp"), List.of(Roles.SN_INCIDENT_READ));
        assertThatThrownBy(() -> service.create(
                new CreateIncidentRequest("A", "B", "Network", "vpn", 2, 2), readOnly))
                .isInstanceOf(ForbiddenException.class);

        // Employee restricted to scope=mine, ITIL restricted from scope=all
        assertThatThrownBy(() -> service.list("team", null, null, null, null, 0, 10, employee))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.list("all", null, null, null, null, 0, 10, priya))
                .isInstanceOf(ForbiddenException.class);

        when(client.queryIncidents(contains("state=2"), anyInt(), anyInt()))
                .thenReturn(new PagedRemoteIncidents(List.of(remote("sn1", "INC1", "2", "1", "g-sd", "u-priya", "")), 1));
        var res = service.list("team", "IN_PROGRESS", "Network", "vpn", "core", 0, 20, adminMim);
        assertThat(res.items()).hasSize(1);
    }

    /** Verifies detail visibility, work-note redaction for employees, and sync failure logging on update errors. */
    @Test
    void getFiltersWorkNotesForEmployeesAndHandlesUpdateSyncFailures() {
        ServiceNowRemoteIncident otherUsersInc = new ServiceNowRemoteIncident(
                "sn-1", "INC001", "Short", "Desc", "2", "In Progress", "1", "1", "1", "Network", "network",
                "vpn", "VPN", "g-sd", "Service Desk", "u-priya", "Priya", "u-other-caller", "Other Caller",
                "", "", "", "", "", "", "", "", "", "", "", "", "", "", "INC001",
                "2026-12-01 09:00:00", "", "", "2026-12-01 09:00:00");
        when(client.fetchIncident("INC001")).thenReturn(otherUsersInc);

        // Employee who is not caller cannot view
        assertThatThrownBy(() -> service.get("INC001", employee))
                .isInstanceOf(NotFoundException.class);

        // Another ITIL group cannot view
        assertThatThrownBy(() -> service.get("INC001", saiOtherGroup))
                .isInstanceOf(ForbiddenException.class);

        // Caller employee sees comments but work_notes are hidden
        ServiceNowRemoteIncident callerOwned = new ServiceNowRemoteIncident(
                "sn-1", "INC001", "Short", "Desc", "1", "New", "2", "2", "3", "Network", "network",
                "vpn", "VPN", "g-sd", "Service Desk", "u-priya", "Priya", "u-rohan", "Rohan",
                "", "", "", "", "", "", "", "", "", "", "", "", "", "", "INC001",
                "2026-12-01 09:00:00", "", "", "2026-12-01 09:00:00");
        when(client.fetchIncident("sn-1")).thenReturn(callerOwned);
        when(client.fetchIncidentSlas("sn-1")).thenReturn(
                List.of(new ServiceNowSlaRecord("sla1", "P3 Resolution", "In progress", "40", "2026-12-02 09:00:00", false)));
        when(assignmentClient.directory()).thenReturn(new DirectoryResponse(
                List.of(new DirectoryUserDto("u-priya", "Priya Nair", "priya@icc.com", "g-sd", "Service Desk",
                        List.of("Service Desk"), List.of("g-sd"), List.of(Roles.ITIL))),
                List.of(), Instant.now()));
        when(client.fetchIncidentJournalEntries("sn-1")).thenReturn(List.of(
                new ServiceNowJournalEntry("j1", "sn-1", "work_notes", "Internal note", "priya@icc.com", "2026-12-01 09:05:00"),
                new ServiceNowJournalEntry("j2", "sn-1", "comments", "Visible reply", "priya@icc.com", "2026-12-01 09:06:00")));

        IncidentDetailResponse detail = service.get("sn-1", employee);
        assertThat(detail.comments()).hasSize(1);
        assertThat(detail.comments().get(0).body()).isEqualTo("Visible reply");
        assertThat(detail.incident().slas()).hasSize(1);

        // Update failure logs sync failure via SyncService and rethrows
        when(client.resolveCategoryValue("network")).thenReturn("network");
        when(client.resolveCategoryValue("database")).thenReturn("database");
        when(client.fetchSubcategories("database")).thenReturn(
                new IncidentSubcategoriesResponse("database", false, List.of()));
        when(client.patchIncident(eq("sn-1"), any())).thenThrow(new ResourceAccessException("SN down"));

        assertThatThrownBy(() -> service.update("sn-1",
                new UpdateIncidentRequest("database", null, 1, 1, "Updated desc", null, null, null, null, null), priya))
                .isInstanceOf(ResourceAccessException.class);
        verify(syncService).recordSyncFailure(eq("INC001"), eq("sn-1"), eq("UPDATE"), any(), any(), eq("u-priya"));
    }

    /** Verifies accept, resolve, reopen, close, reassign, pull, and comment workflows and conflict guards. */
    @Test
    void lifecycleAcceptResolveReopenCloseReassignPullAndCommentsWorkEndToEnd() {
        ServiceNowRemoteIncident newInc = remote("sn-2", "INC002", "1", "2", "g-sd", "", "");
        ServiceNowRemoteIncident progInc = remote("sn-2", "INC002", "2", "2", "g-sd", "u-priya", "");
        ServiceNowRemoteIncident resInc = remote("sn-2", "INC002", "6", "2", "g-sd", "u-priya", "");
        ServiceNowRemoteIncident closedInc = remote("sn-2", "INC002", "7", "2", "g-sd", "u-priya", "");

        // Reopen validations and conflicts
        assertThatThrownBy(() -> service.reopen("INC002", new ReopenRequest("   "), priya))
                .isInstanceOf(BadRequestException.class);
        when(client.fetchIncident("INC002")).thenReturn(closedInc);
        assertThatThrownBy(() -> service.reopen("INC002", new ReopenRequest("Still broken"), priya))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.close("INC002", priya))
                .isInstanceOf(ConflictException.class);

        when(client.fetchIncident("INC002")).thenReturn(newInc);
        assertThatThrownBy(() -> service.reopen("INC002", new ReopenRequest("Need fix"), priya))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.close("INC002", priya))
                .isInstanceOf(ConflictException.class);

        // Wrong ITIL group cannot accept
        assertThatThrownBy(() -> service.accept("INC002", saiOtherGroup))
                .isInstanceOf(ForbiddenException.class);

        // Accept -> Resolve -> Reopen -> Close -> Reassign -> Pull -> AddComment
        when(client.patchIncident(eq("sn-2"), any())).thenReturn(progInc);
        assertThat(service.accept("INC002", priya).state()).isEqualTo("IN_PROGRESS");

        when(client.resolveCloseCode("permanent")).thenReturn("Resolved - Permanent Fix Applied");
        when(client.patchIncident(eq("sn-2"), any())).thenReturn(resInc);
        assertThat(service.resolve("INC002", new ResolveRequest("permanent", "Patched"), priya).state())
                .isEqualTo("RESOLVED");

        when(client.fetchIncident("INC002")).thenReturn(resInc);
        when(client.patchIncident(eq("sn-2"), any())).thenReturn(progInc);
        assertThat(service.reopen("INC002", new ReopenRequest("Reoccurred"), priya).state())
                .isEqualTo("IN_PROGRESS");

        when(client.patchIncident(eq("sn-2"), any())).thenReturn(closedInc);
        assertThat(service.close("INC002", priya).allowedActions()).containsExactly("PULL");

        when(client.fetchIncident("INC002")).thenReturn(progInc);
        when(client.patchIncident(eq("sn-2"), any())).thenReturn(progInc);
        service.reassign("INC002", "g-net", priya);
        service.pullFromServiceNow("INC002", priya);

        when(client.fetchIncidentJournalEntries("sn-2")).thenReturn(List.of(
                new ServiceNowJournalEntry("jn-1", "sn-2", "work_notes", "Checking logs", "priya@icc.com", "2026-12-01 10:00:00")));
        var comment = service.addComment("INC002", new AddCommentRequest(CommentType.WORK_NOTE, "Checking logs"), priya);
        assertThat(comment.id()).isEqualTo("jn-1");
    }

    /** Verifies proposing, approving, rejecting, listing, and internally linking Major Incidents. */
    @Test
    void majorIncidentProposalApproveRejectAndInternalLinkFollowAllRules() {
        ServiceNowRemoteIncident progUnassigned = remote("sn-3", "INC003", "2", "1", "g-sd", "", "");
        ServiceNowRemoteIncident proposedByPriya = new ServiceNowRemoteIncident(
                "sn-3", "INC003", "Outage", "All down", "2", "In Progress", "1", "1", "1",
                "Network", "network", "vpn", "VPN", "g-sd", "Service Desk", "u-priya", "Priya",
                "u-rohan", "Rohan", "", "", "PROPOSED", "", "u-priya", "Priya",
                "2026-12-01 09:00:00", "Site-wide outage", "", "", "", "", "", "", "INC003",
                "2026-12-01 08:00:00", "", "", "2026-12-01 09:00:00");
        ServiceNowRemoteIncident declaredMi = new ServiceNowRemoteIncident(
                "sn-3", "INC003", "Outage", "All down", "2", "In Progress", "1", "1", "1",
                "Network", "network", "vpn", "VPN", "g-sd", "Service Desk", "u-priya", "Priya",
                "u-rohan", "Rohan", "", "", "DECLARED", "MI-0001", "u-priya", "Priya",
                "2026-12-01 09:00:00", "Site-wide outage", "", "u-mohit", "Mohit", "2026-12-01 09:05:00",
                "", "", "INC003", "2026-12-01 08:00:00", "", "", "2026-12-01 09:05:00");

        // Propose Major validations
        assertThatThrownBy(() -> service.proposeMajor("INC003", new ProposeMajorIncidentRequest("  "), priya))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.proposeMajor("INC003", new ProposeMajorIncidentRequest("Outage"), employee))
                .isInstanceOf(ForbiddenException.class);

        when(client.fetchIncident("INC003")).thenReturn(progUnassigned);
        when(client.patchIncident(eq("sn-3"), any())).thenReturn(proposedByPriya);
        IncidentResponse proposed = service.proposeMajor("INC003",
                new ProposeMajorIncidentRequest("Site-wide outage"), priya);
        assertThat(proposed.majorIncidentState()).isEqualTo("PROPOSED");

        // Same proposer who happens to have MIM role cannot self-approve
        JwtClaims priyaMim = new JwtClaims("u-priya", "priya@icc.com", "Priya",
                "Service Desk", "g-sd", List.of("Service Desk"), List.of("g-sd"),
                List.of(Roles.ITIL, Roles.MAJOR_INCIDENT_MANAGER));
        when(client.fetchIncident("INC003")).thenReturn(proposedByPriya);
        assertThatThrownBy(() -> service.approveMajorProposal("INC003", new ApproveMajorProposalRequest("ok", null), priyaMim))
                .isInstanceOf(ForbiddenException.class);

        // MIM approves even when majorIncidentSyncClient fails (best-effort callback resilience)
        when(client.patchIncident(eq("sn-3"), any())).thenReturn(declaredMi);
        doThrow(new RuntimeException("MI service restarting")).when(majorIncidentSyncClient).sync(anyString(), anyString());
        IncidentResponse approved = service.approveMajorProposal(
                "INC003", new ApproveMajorProposalRequest("Approved for war room", null), adminMim);
        assertThat(approved.majorIncidentState()).isEqualTo("DECLARED");

        // Reject requires comment & pending state
        assertThatThrownBy(() -> service.rejectMajorProposal("INC003", new RejectMajorProposalRequest(" "), adminMim))
                .isInstanceOf(BadRequestException.class);
        when(client.patchIncident(eq("sn-3"), any())).thenReturn(progUnassigned);
        IncidentResponse rejected = service.rejectMajorProposal("INC003", new RejectMajorProposalRequest("P2 only"), adminMim);
        assertThat(rejected.majorIncidentState()).isNull();

        // Proposals list RBAC
        assertThatThrownBy(() -> service.listMajorProposals(0, 10, priya))
                .isInstanceOf(ForbiddenException.class);
        when(client.queryIncidents(contains("PROPOSED"), anyInt(), anyInt()))
                .thenReturn(new PagedRemoteIncidents(List.of(proposedByPriya), 1));
        assertThat(service.listMajorProposals(0, 10, adminMim).items()).hasSize(1);

        // Internal link and lookup
        when(client.fetchIncident("sn-3")).thenReturn(declaredMi);
        service.linkMajorIncident("sn-3", new MajorIncidentLinkRequest("MITIGATING", "u-mohit", "Critical"), adminMim);
        assertThat(service.getInternal("sn-3").majorIncidentNumber()).isEqualTo("MI-0001");
        when(mappingRepository.findBySnSysId("sn-3")).thenReturn(Optional.empty());
        assertThat(service.toResponseWithMapping(declaredMi).number()).isEqualTo("INC003");
    }

    /** Builds a synthetic {@link ServiceNowRemoteIncident} fixture for extended service tests. */
    private static ServiceNowRemoteIncident remote(String sysId, String number, String state, String prio,
                                                   String groupSysId, String assignedToSysId, String miState) {
        return new ServiceNowRemoteIncident(sysId, number, "Short desc", "Full desc", state,
                ServiceNowClient.describeServiceNowState(state), "2", "2", prio, "Network", "network",
                "vpn", "VPN", groupSysId, "Service Desk", assignedToSysId, assignedToSysId,
                "u-rohan", "Rohan", "", "", miState, "", "", "", "", "", "", "", "", "", "", "",
                number, "2026-12-01 08:00:00", "", "", "2026-12-01 09:00:00");
    }
}
