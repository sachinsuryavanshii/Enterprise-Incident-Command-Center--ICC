package com.icc.incident.service;

import com.icc.common.audit.AuditService;
import com.icc.common.error.BadRequestException;
import com.icc.common.error.ConflictException;
import com.icc.common.error.ForbiddenException;
import com.icc.common.error.NotFoundException;
import com.icc.common.jwt.JwtClaims;
import com.icc.common.jwt.Roles;
import com.icc.common.page.PageResponse;
import com.icc.incident.client.AssignmentClient;
import com.icc.incident.client.AssignmentClient.DirectoryResponse;
import com.icc.incident.client.AssignmentClient.DirectoryUserDto;
import com.icc.incident.client.MajorIncidentSyncClient;
import com.icc.incident.dto.AddCommentRequest;
import com.icc.incident.dto.ApproveMajorProposalRequest;
import com.icc.incident.dto.CommentResponse;
import com.icc.incident.dto.CreateIncidentRequest;
import com.icc.incident.dto.IncidentDetailResponse;
import com.icc.incident.dto.IncidentMetadataResponse;
import com.icc.incident.dto.IncidentMetadataResponse.ChoiceOption;
import com.icc.incident.dto.IncidentResponse;
import com.icc.incident.dto.IncidentResponse.SlaInfo;
import com.icc.incident.dto.IncidentSubcategoriesResponse;
import com.icc.incident.dto.InternalIncidentResponse;
import com.icc.incident.dto.MajorIncidentLinkRequest;
import com.icc.incident.dto.ProposeMajorIncidentRequest;
import com.icc.incident.dto.ReopenRequest;
import com.icc.incident.dto.RejectMajorProposalRequest;
import com.icc.incident.dto.ResolveRequest;
import com.icc.incident.dto.UpdateIncidentRequest;
import com.icc.incident.entity.CommentType;
import com.icc.incident.entity.IncidentSyncMapping;
import com.icc.incident.repository.IncidentSyncMappingRepository;
import com.icc.incident.servicenow.ServiceNowClient;
import com.icc.incident.servicenow.ServiceNowDtos.PagedRemoteIncidents;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowJournalEntry;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowRemoteIncident;
import com.icc.incident.servicenow.ServiceNowSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Orchestrates incident operations directly against ServiceNow REST Table API.
 * Enforces RBAC checks while delegating priority calculation, category routing,
 * state transitions, and SLAs exclusively to ServiceNow workflows/rules.
 */
@Service
public class IncidentService {

    private static final Logger log = LoggerFactory.getLogger(IncidentService.class);
    private static final DateTimeFormatter SN_LOCAL_UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter SN_UTC_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    private final ServiceNowClient client;
    private final ServiceNowSyncService syncService;
    private final IncidentSyncMappingRepository mappingRepository;
    private final AssignmentClient assignmentClient;
    private final MajorIncidentSyncClient majorIncidentSyncClient;
    private final AuditService auditService;

    /**
     * Creates an incident service orchestrating ServiceNow API calls, local sync state, and directory lookups.
     *
     * @param client ServiceNow REST API client
     * @param syncService bidirectional synchronization service
     * @param mappingRepository repository for {@link IncidentSyncMapping} records
     * @param assignmentClient Feign client for assignment directory lookups
     * @param majorIncidentSyncClient Feign client for notifying major-incident-service
     * @param auditService audit trail recorder
     */
    public IncidentService(ServiceNowClient client,
                           ServiceNowSyncService syncService,
                           IncidentSyncMappingRepository mappingRepository,
                           AssignmentClient assignmentClient,
                           MajorIncidentSyncClient majorIncidentSyncClient,
                           AuditService auditService) {
        this.client = client;
        this.syncService = syncService;
        this.mappingRepository = mappingRepository;
        this.assignmentClient = assignmentClient;
        this.majorIncidentSyncClient = majorIncidentSyncClient;
        this.auditService = auditService;
    }

    /**
     * Creates a new incident in ServiceNow after validating caller permissions, category, and subcategory.
     *
     * @param request incident creation payload
     * @param caller authenticated caller claims
     * @return mapped incident response
     * @throws ForbiddenException if caller lacks both {@code itil} and {@code catalog} roles
     */
    public IncidentResponse create(CreateIncidentRequest request, JwtClaims caller) {
        if (!caller.hasAnyRole(Roles.ITIL, Roles.CATALOG)) {
            throw new ForbiddenException("You do not have permission to create incidents");
        }
        String snCategory = resolveCategorySafe(request.category());
        String resolvedSubcategory = validateAndResolveSubcategory(snCategory, request.subcategory(), false);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("short_description", request.shortDescription().trim());
        payload.put("description", request.description().trim());
        payload.put("category", snCategory);
        if (resolvedSubcategory != null && !resolvedSubcategory.isBlank()) {
            payload.put("subcategory", resolvedSubcategory);
        }
        payload.put("impact", String.valueOf(request.impact()));
        payload.put("urgency", String.valueOf(request.urgency()));
        payload.put("caller_id", caller.userSysId());
        payload.put("correlation_display", "ICC");

        ServiceNowRemoteIncident created = client.createIncident(payload);
        IncidentSyncMapping mapping = syncService.recordSynced(
                created, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "INCIDENT_CREATED");
        return toResponse(created, mapping, List.of(), caller);
    }

    /**
     * Queries ServiceNow incidents scoped to the caller's role and optional filter criteria.
     *
     * @param scopeText visibility scope ({@code mine}, {@code team}, or {@code all})
     * @param stateText optional state filter
     * @param categoryText optional category filter
     * @param subcategoryText optional subcategory filter
     * @param q optional text query matched against short description, number, or description
     * @param page zero-based page index
     * @param size page size
     * @param caller authenticated caller claims
     * @return paginated list of incident responses
     * @throws ForbiddenException if caller requests a scope disallowed for their role
     */
    public PageResponse<IncidentResponse> list(String scopeText, String stateText,
                                               String categoryText, String subcategoryText,
                                               String q, int page, int size, JwtClaims caller) {
        String scope = scopeText == null ? "mine" : scopeText.trim().toLowerCase();
        if (caller.isEmployee() && !"mine".equals(scope)) {
            throw new ForbiddenException("Employees can only view their own reported incidents");
        }
        if (caller.isItilEngineer() && "all".equals(scope)) {
            throw new ForbiddenException("ITIL engineers can only view incidents in their own group or reported by themselves");
        }

        List<String> clauses = new ArrayList<>();
        if (caller.isEmployee() || "mine".equals(scope)) {
            if (caller.isEmployee()) {
                clauses.add("caller_id=" + caller.userSysId());
            } else {
                clauses.add("caller_id=" + caller.userSysId() + "^ORassigned_to=" + caller.userSysId());
            }
        } else if (caller.isItilEngineer() || "team".equals(scope)) {
            String groupCsv = String.join(",", caller.groupSysIds());
            if (!groupCsv.isBlank()) {
                clauses.add("assignment_groupIN" + groupCsv
                        + "^ORcaller_id=" + caller.userSysId()
                        + "^ORassigned_to=" + caller.userSysId());
            } else {
                clauses.add("caller_id=" + caller.userSysId()
                        + "^ORassigned_to=" + caller.userSysId());
            }
        }

        if (stateText != null && !stateText.isBlank()) {
            clauses.add("state=" + ServiceNowClient.toServiceNowState(stateText));
        }
        if (categoryText != null && !categoryText.isBlank()) {
            clauses.add("category=" + resolveCategorySafe(categoryText));
        }
        if (subcategoryText != null && !subcategoryText.isBlank()) {
            clauses.add("subcategory=" + subcategoryText.trim().toLowerCase());
        }
        if (q != null && !q.isBlank()) {
            String s = q.trim();
            clauses.add("short_descriptionLIKE" + s + "^ORnumberLIKE" + s + "^ORdescriptionLIKE" + s);
        }
        clauses.add("ORDERBYDESCsys_updated_on");

        PagedRemoteIncidents remotePage = client.queryIncidents(String.join("^", clauses), page * size, size);
        List<String> sysIds = remotePage.items().stream().map(ServiceNowRemoteIncident::sysId).toList();
        Map<String, IncidentSyncMapping> mappings = mappingRepository.findBySnSysIdIn(sysIds).stream()
                .collect(Collectors.toMap(IncidentSyncMapping::getSnSysId, Function.identity(), (a, b) -> a));

        List<IncidentResponse> responses = new ArrayList<>();
        for (ServiceNowRemoteIncident remote : remotePage.items()) {
            IncidentSyncMapping mapping = mappings.get(remote.sysId());
            if (mapping == null) {
                mapping = syncService.recordSynced(remote, ServiceNowSyncService.SOURCE_SERVICENOW, null, null);
            }
            responses.add(toResponse(remote, mapping, List.of(), caller));
        }
        return new PageResponse<>(responses, remotePage.totalCount(), page, size);
    }

    /**
     * Fetches full incident details, attached SLAs, and role-filtered journal comments from ServiceNow.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param caller authenticated caller claims
     * @return incident detail response with SLA records and visible comments
     */
    public IncidentDetailResponse get(String sysIdOrNumber, JwtClaims caller) {
        ServiceNowRemoteIncident remote = client.fetchIncident(sysIdOrNumber);
        enforceVisible(remote, caller, sysIdOrNumber);
        IncidentSyncMapping mapping = syncService.recordSynced(
                remote, ServiceNowSyncService.SOURCE_SERVICENOW, null, null);

        List<SlaInfo> slas = client.fetchIncidentSlas(remote.sysId()).stream()
                .map(s -> new SlaInfo(s.sysId(), s.slaName(), s.stage(), s.percentage(), s.plannedEndTime(), s.breached()))
                .toList();

        DirectoryResponse directory = safeDirectory();
        List<CommentResponse> comments = new ArrayList<>();
        for (ServiceNowJournalEntry j : client.fetchIncidentJournalEntries(remote.sysId())) {
            CommentType type = "work_notes".equalsIgnoreCase(j.element()) ? CommentType.WORK_NOTE : CommentType.COMMENT;
            if (caller.isEmployee() && type == CommentType.WORK_NOTE) {
                continue;
            }
            DirectoryUserDto matchedAuthor = findDirectoryUser(directory, j.createdBy());
            comments.add(new CommentResponse(
                    j.sysId(),
                    remote.number(),
                    type,
                    j.value().trim(),
                    matchedAuthor != null ? matchedAuthor.snUserSysId() : null,
                    matchedAuthor != null ? matchedAuthor.fullName() : j.createdBy(),
                    ServiceNowSyncService.SOURCE_SERVICENOW,
                    j.sysId(),
                    ServiceNowSyncService.SYNC_SYNCED,
                    parseSnUtc(j.createdOn())));
        }
        return new IncidentDetailResponse(toResponse(remote, mapping, slas, caller), comments);
    }

    /**
     * Applies partial updates to an incident in ServiceNow after checking management rights and subcategory validity.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param request partial incident update payload
     * @param caller authenticated caller claims
     * @return updated incident response
     */
    public IncidentResponse update(String sysIdOrNumber, UpdateIncidentRequest request, JwtClaims caller) {
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        requireCanManage(existing, caller);

        Map<String, Object> patch = new LinkedHashMap<>();
        String existingCategory = resolveCategorySafe(
                existing.categoryValue() != null && !existing.categoryValue().isBlank()
                        ? existing.categoryValue()
                        : existing.category());
        boolean categoryChanged = false;
        String targetCategory = existingCategory;
        if (request.category() != null && !request.category().isBlank()) {
            targetCategory = resolveCategorySafe(request.category());
            categoryChanged = !targetCategory.equalsIgnoreCase(existingCategory);
            patch.put("category", targetCategory);
        }
        if (request.subcategory() != null) {
            String resolvedSubcategory = validateAndResolveSubcategory(targetCategory, request.subcategory(), true);
            patch.put("subcategory", resolvedSubcategory == null ? "" : resolvedSubcategory);
        } else if (categoryChanged && existing.subcategory() != null && !existing.subcategory().isBlank()) {
            String existingSubInNewCat = validateAndResolveSubcategoryIfPresent(targetCategory, existing.subcategory());
            if (existingSubInNewCat == null) {
                IncidentSubcategoriesResponse subMeta = client.fetchSubcategories(targetCategory);
                if (subMeta != null && subMeta.required() && !subMeta.subcategories().isEmpty()) {
                    throw new BadRequestException("Subcategory is required by ServiceNow for category '" + targetCategory + "'");
                }
                patch.put("subcategory", "");
            }
        }
        if (request.impact() != null) {
            patch.put("impact", String.valueOf(request.impact()));
        }
        if (request.urgency() != null) {
            patch.put("urgency", String.valueOf(request.urgency()));
        }
        if (request.description() != null && !request.description().isBlank()) {
            patch.put("description", request.description().trim());
        }
        if (request.assignedGroupSysId() != null && !request.assignedGroupSysId().isBlank()) {
            patch.put("assignment_group", request.assignedGroupSysId().trim());
        }
        if (request.assignedToSysId() != null) {
            patch.put("assigned_to", request.assignedToSysId().trim());
        }
        if (request.resolutionCode() != null && !request.resolutionCode().isBlank()) {
            patch.put("close_code", client.resolveCloseCode(request.resolutionCode()));
        }
        if (request.resolutionNotes() != null && !request.resolutionNotes().isBlank()) {
            patch.put("close_notes", request.resolutionNotes().trim());
        }
        if (request.state() != null && !request.state().isBlank()) {
            patch.put("state", ServiceNowClient.toServiceNowState(request.state()));
        }

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "UPDATE", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "INCIDENT_UPDATED");
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Appends a public comment or internal work note to an incident in ServiceNow and resolves its journal {@code sys_id}.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param request comment type and body
     * @param caller authenticated caller claims
     * @return created comment response
     */
    public CommentResponse addComment(String sysIdOrNumber, AddCommentRequest request, JwtClaims caller) {
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        requireCanManage(existing, caller);

        String trimmed = request.body().trim();
        String field = request.type() == CommentType.WORK_NOTE ? "work_notes" : "comments";
        Map<String, Object> patch = Map.of(field, trimmed);

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "COMMENT", patch, caller.userSysId());
        syncService.recordSynced(updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "COMMENT_ADDED");

        List<ServiceNowJournalEntry> entries = client.fetchIncidentJournalEntries(existing.sysId());
        String snJournalSysId = null;
        for (int i = entries.size() - 1; i >= 0; i--) {
            ServiceNowJournalEntry e = entries.get(i);
            if (e.element().equalsIgnoreCase(field) && e.value().trim().equals(trimmed)) {
                snJournalSysId = e.sysId();
                break;
            }
        }
        String authorName = caller.fullName() != null && !caller.fullName().isBlank() ? caller.fullName() : caller.email();
        return new CommentResponse(
                snJournalSysId != null ? snJournalSysId : existing.sysId() + "-" + System.currentTimeMillis(),
                updated.number(),
                request.type(),
                trimmed,
                caller.userSysId(),
                authorName,
                ServiceNowSyncService.SOURCE_ICC,
                snJournalSysId,
                ServiceNowSyncService.SYNC_SYNCED,
                LocalDateTime.now());
    }

    /**
     * Transitions an incident to In Progress and assigns it to the calling ITIL engineer.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param caller authenticated caller claims
     * @return updated incident response
     */
    public IncidentResponse accept(String sysIdOrNumber, JwtClaims caller) {
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        requireCanManage(existing, caller);

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("state", "2");
        patch.put("assigned_to", caller.userSysId());
        patch.put("work_notes", "Accepted in ICC by " + displayCaller(caller));

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "ACCEPT", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "INCIDENT_ACCEPTED");
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Resolves an incident in ServiceNow with the resolved close code and resolution notes.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param request resolution code and notes payload
     * @param caller authenticated caller claims
     * @return updated incident response
     */
    public IncidentResponse resolve(String sysIdOrNumber, ResolveRequest request, JwtClaims caller) {
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        requireCanManage(existing, caller);

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("state", "6");
        patch.put("close_code", client.resolveCloseCode(request.resolutionCode()));
        patch.put("close_notes", request.resolutionNotes().trim());
        if (existing.assignedToSysId().isBlank()) {
            patch.put("assigned_to", caller.userSysId());
        }
        patch.put("work_notes", "Resolved in ICC by " + displayCaller(caller) + ": " + request.resolutionNotes().trim());

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "RESOLVE", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "INCIDENT_RESOLVED");
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Reopens a Resolved incident back to In Progress with a required reason comment.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param request reopen reason payload
     * @param caller authenticated caller claims
     * @return updated incident response
     * @throws BadRequestException if the reopen reason is blank
     * @throws ConflictException if the incident is not currently in {@code RESOLVED} state
     */
    public IncidentResponse reopen(String sysIdOrNumber, ReopenRequest request, JwtClaims caller) {
        String reason = request != null && request.reason() != null ? request.reason().trim() : "";
        if (reason.isBlank()) {
            throw new BadRequestException("Reopen reason is required");
        }
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        requireCanManage(existing, caller);

        String currentNormState = ServiceNowClient.toNormalizedStateName(existing.state());
        if ("CLOSED".equals(currentNormState) || "CANCELLED".equals(currentNormState)) {
            throw new ConflictException("Closed or Canceled incidents cannot be reopened");
        }
        if (!"RESOLVED".equals(currentNormState)) {
            throw new ConflictException(
                    "Only Resolved incidents can be reopened (current state: " + existing.stateLabel() + ")");
        }

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("state", "2");
        if (existing.assignedToSysId().isBlank()) {
            patch.put("assigned_to", caller.userSysId());
        }
        patch.put("comments", "Reopened in ICC by " + displayCaller(caller) + ": " + reason);

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "REOPEN", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "INCIDENT_REOPENED");
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Closes a Resolved incident in ServiceNow.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param caller authenticated caller claims
     * @return updated incident response
     * @throws ConflictException if the incident is already closed/canceled or not yet resolved
     */
    public IncidentResponse close(String sysIdOrNumber, JwtClaims caller) {
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        requireCanManage(existing, caller);

        String currentNormState = ServiceNowClient.toNormalizedStateName(existing.state());
        if ("CLOSED".equals(currentNormState) || "CANCELLED".equals(currentNormState)) {
            throw new ConflictException("Incident is already " + existing.stateLabel());
        }
        if (!"RESOLVED".equals(currentNormState)) {
            throw new ConflictException(
                    "Only Resolved incidents can be closed (current state: " + existing.stateLabel() + ")");
        }

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("state", "7");
        patch.put("work_notes", "Closed in ICC by " + displayCaller(caller));

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "CLOSE", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "INCIDENT_CLOSED");
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Reassigns an incident to a different support group and clears any previous assignee.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param groupSysId target ServiceNow assignment group {@code sys_id}
     * @param caller authenticated caller claims
     * @return updated incident response
     */
    public IncidentResponse reassign(String sysIdOrNumber, String groupSysId, JwtClaims caller) {
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        requireCanManage(existing, caller);

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("assignment_group", groupSysId.trim());
        patch.put("assigned_to", "");
        patch.put("work_notes", "Reassigned in ICC by " + displayCaller(caller));

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "REASSIGN", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "INCIDENT_REASSIGNED");
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Pulls the latest incident snapshot from ServiceNow and records it in the local sync mapping.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param caller authenticated caller claims
     * @return refreshed incident response
     */
    public IncidentResponse pullFromServiceNow(String sysIdOrNumber, JwtClaims caller) {
        ServiceNowRemoteIncident remote = client.fetchIncident(sysIdOrNumber);
        requireCanManage(remote, caller);
        IncidentSyncMapping mapping = syncService.recordSynced(
                remote, ServiceNowSyncService.SOURCE_SERVICENOW, caller.userSysId(), "SERVICENOW_PULLED");
        return toResponse(remote, mapping, List.of(), caller);
    }

    /**
     * Lists incidents in {@code PROPOSED} Major Incident state awaiting Major Incident Manager review.
     *
     * @param page zero-based page index
     * @param size page size
     * @param caller authenticated caller claims
     * @return paginated list of proposed Major Incidents
     * @throws ForbiddenException if caller lacks {@code major_incident_manager} role
     */
    public PageResponse<IncidentResponse> listMajorProposals(int page, int size, JwtClaims caller) {
        if (caller == null || !caller.hasRole(Roles.MAJOR_INCIDENT_MANAGER)) {
            throw new ForbiddenException("Only Major Incident Managers can review Major Incident proposals");
        }
        PagedRemoteIncidents remotePage = client.queryIncidents(
                "u_major_incident_state=PROPOSED^ORDERBYDESCu_major_proposed_at", page * size, size);
        List<String> sysIds = remotePage.items().stream().map(ServiceNowRemoteIncident::sysId).toList();
        Map<String, IncidentSyncMapping> mappings = mappingRepository.findBySnSysIdIn(sysIds).stream()
                .collect(Collectors.toMap(IncidentSyncMapping::getSnSysId, Function.identity(), (a, b) -> a));

        List<IncidentResponse> responses = new ArrayList<>();
        for (ServiceNowRemoteIncident remote : remotePage.items()) {
            IncidentSyncMapping mapping = mappings.get(remote.sysId());
            if (mapping == null) {
                mapping = syncService.recordSynced(remote, ServiceNowSyncService.SOURCE_SERVICENOW, null, null);
            }
            responses.add(toResponse(remote, mapping, List.of(), caller));
        }
        return new PageResponse<>(responses, remotePage.totalCount(), page, size);
    }

    /**
     * Proposes an In Progress incident as a Major Incident with business impact justification.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param request proposal justification payload
     * @param caller authenticated ITIL caller claims
     * @return updated incident response in {@code PROPOSED} state
     */
    public IncidentResponse proposeMajor(String sysIdOrNumber, ProposeMajorIncidentRequest request, JwtClaims caller) {
        if (caller == null || !caller.hasRole(Roles.ITIL)) {
            throw new ForbiddenException("Only ITIL engineers can propose a Major Incident");
        }
        String reason = request != null && request.reason() != null ? request.reason().trim() : "";
        if (reason.isBlank()) {
            throw new BadRequestException("Justification / business impact reason is required");
        }

        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        enforceVisible(existing, caller, sysIdOrNumber);

        String assignedTo = existing.assignedToSysId() == null ? "" : existing.assignedToSysId().trim();
        if (!assignedTo.isBlank() && !Objects.equals(assignedTo, caller.userSysId())) {
            String assigneeLabel = existing.assignedToName() == null || existing.assignedToName().isBlank()
                    ? assignedTo : existing.assignedToName();
            throw new ForbiddenException(
                    "Only the engineer assigned to this incident (" + assigneeLabel + ") can propose it as a Major Incident");
        }

        String normState = ServiceNowClient.toNormalizedStateName(existing.state());
        if (!"IN_PROGRESS".equals(normState)) {
            throw new ConflictException(
                    "Only In Progress incidents can be proposed as Major Incidents (current state: " + existing.stateLabel() + ")");
        }

        String existingMiState = existing.majorIncidentState() == null ? "" : existing.majorIncidentState().trim();
        if ("PROPOSED".equalsIgnoreCase(existingMiState)) {
            throw new ConflictException("A Major Incident proposal is already pending review for " + existing.number());
        }
        if (!existingMiState.isBlank()) {
            throw new ConflictException(
                    "Incident " + existing.number() + " is already a Major Incident (" + existingMiState + ")");
        }

        String nowUtc = nowSnUtc();
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("u_major_incident_state", "PROPOSED");
        patch.put("u_major_proposed_by", caller.userSysId());
        patch.put("u_major_proposed_at", nowUtc);
        patch.put("u_major_proposal_reason", reason);
        patch.put("u_major_rejection_reason", "");
        patch.put("u_major_reviewed_by", "");
        patch.put("u_major_reviewed_at", "");
        if (assignedTo.isBlank()) {
            patch.put("assigned_to", caller.userSysId());
        }
        patch.put("work_notes", "[MI-PROPOSAL][PROPOSED] Proposed by " + displayCaller(caller)
                + " (" + nowUtc + " UTC): " + reason);

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "PROPOSE_MAJOR", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), null);
        auditService.record(caller.userSysId(), "MAJOR_INCIDENT_PROPOSED", "INCIDENT", updated.number(),
                "sn_sys_id=" + updated.sysId() + ", reason=" + reason);
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Approves a pending Major Incident proposal (preventing self-approval) and notifies major-incident-service.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param request optional approval comment and commander override
     * @param caller authenticated Major Incident Manager claims
     * @return updated incident response in {@code DECLARED} Major Incident state
     */
    public IncidentResponse approveMajorProposal(String sysIdOrNumber,
                                                 ApproveMajorProposalRequest request,
                                                 JwtClaims caller) {
        if (caller == null || !caller.hasRole(Roles.MAJOR_INCIDENT_MANAGER)) {
            throw new ForbiddenException("Only Major Incident Managers can approve proposals");
        }
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        String existingMiState = existing.majorIncidentState() == null ? "" : existing.majorIncidentState().trim();
        if (!"PROPOSED".equalsIgnoreCase(existingMiState)) {
            throw new ConflictException("Incident " + existing.number()
                    + " does not have a pending Major Incident proposal (current state: "
                    + (existingMiState.isBlank() ? "None" : existingMiState) + ")");
        }
        if (Objects.equals(caller.userSysId(), existing.majorProposedBySysId())) {
            throw new ForbiddenException("Proposer cannot approve their own Major Incident proposal");
        }

        String nowUtc = nowSnUtc();
        String comment = request != null && request.comment() != null ? request.comment().trim() : "";
        String commanderSysId = request != null && request.commanderSysId() != null && !request.commanderSysId().isBlank()
                ? request.commanderSysId().trim()
                : (!existing.assignedToSysId().isBlank() ? existing.assignedToSysId() : caller.userSysId());
        String impactSummary = !existing.majorProposalReason().isBlank()
                ? existing.majorProposalReason()
                : existing.shortDescription();

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("u_major_incident_state", "DECLARED");
        patch.put("u_major_reviewed_by", caller.userSysId());
        patch.put("u_major_reviewed_at", nowUtc);
        patch.put("u_major_declared_by", caller.userSysId());
        patch.put("u_major_declared_at", nowUtc);
        patch.put("u_major_commander", commanderSysId);
        patch.put("u_major_impact_summary", impactSummary);
        patch.put("u_major_rejection_reason", "");
        patch.put("work_notes", "[MI-PROPOSAL][APPROVED] Approved & Major Incident declared by " + displayCaller(caller)
                + " (" + nowUtc + " UTC)" + (comment.isBlank() ? "" : ": " + comment));

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "APPROVE_MAJOR_PROPOSAL", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), null);
        auditService.record(caller.userSysId(), "MAJOR_INCIDENT_PROPOSAL_APPROVED", "INCIDENT", updated.number(),
                "sn_sys_id=" + updated.sysId() + ", mi_number=" + updated.majorIncidentNumber()
                        + (comment.isBlank() ? "" : ", comment=" + comment));
        try {
            majorIncidentSyncClient.sync(updated.sysId(), caller.userSysId());
        } catch (Exception ex) {
            log.warn("Major Incident sync callback failed for {} ({}): {}", updated.number(), updated.sysId(), ex.getMessage());
        }
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Rejects a pending Major Incident proposal with a mandatory comment and restores standard incident state.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param request rejection reason payload
     * @param caller authenticated Major Incident Manager claims
     * @return updated incident response
     */
    public IncidentResponse rejectMajorProposal(String sysIdOrNumber,
                                                RejectMajorProposalRequest request,
                                                JwtClaims caller) {
        if (caller == null || !caller.hasRole(Roles.MAJOR_INCIDENT_MANAGER)) {
            throw new ForbiddenException("Only Major Incident Managers can reject proposals");
        }
        String comment = request != null && request.comment() != null ? request.comment().trim() : "";
        if (comment.isBlank()) {
            throw new BadRequestException("Rejection comment is required");
        }
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        String existingMiState = existing.majorIncidentState() == null ? "" : existing.majorIncidentState().trim();
        if (!"PROPOSED".equalsIgnoreCase(existingMiState)) {
            throw new ConflictException("Incident " + existing.number()
                    + " does not have a pending Major Incident proposal (current state: "
                    + (existingMiState.isBlank() ? "None" : existingMiState) + ")");
        }

        String nowUtc = nowSnUtc();
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("u_major_incident_state", "");
        patch.put("u_major_rejection_reason", comment);
        patch.put("u_major_reviewed_by", caller.userSysId());
        patch.put("u_major_reviewed_at", nowUtc);
        patch.put("state", "2");
        patch.put("work_notes", "[MI-PROPOSAL][REJECTED] Proposal rejected by " + displayCaller(caller)
                + " (" + nowUtc + " UTC): " + comment);

        ServiceNowRemoteIncident updated = executePatchWithRetryLog(existing, "REJECT_MAJOR_PROPOSAL", patch, caller.userSysId());
        IncidentSyncMapping mapping = syncService.recordSynced(
                updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), null);
        auditService.record(caller.userSysId(), "MAJOR_INCIDENT_PROPOSAL_REJECTED", "INCIDENT", updated.number(),
                "sn_sys_id=" + updated.sysId() + ", reason=" + comment);
        return toResponse(updated, mapping, List.of(), caller);
    }

    /**
     * Fetches incident metadata choices (categories, states, close codes) from ServiceNow.
     *
     * @return incident metadata response
     */
    public IncidentMetadataResponse metadata() {
        return client.fetchIncidentMetadata();
    }

    /**
     * Fetches subcategory choice options and mandatory flag for a given category from ServiceNow.
     *
     * @param category raw category value or label
     * @return subcategory options response
     */
    public IncidentSubcategoriesResponse subcategories(String category) {
        return client.fetchSubcategories(category);
    }

    /**
     * Fetches a compact internal representation of an incident for inter-service calls.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @return internal incident response DTO
     */
    public InternalIncidentResponse getInternal(String sysIdOrNumber) {
        ServiceNowRemoteIncident remote = client.fetchIncident(sysIdOrNumber);
        return new InternalIncidentResponse(
                remote.sysId(),
                remote.number(),
                remote.shortDescription(),
                remote.description(),
                remote.category(),
                blankToNull(remote.subcategory()),
                blankToNull(remote.subcategoryLabel()),
                parseInt(remote.priority(), 4),
                ServiceNowClient.toNormalizedStateName(remote.state()),
                remote.stateLabel(),
                remote.callerSysId(),
                remote.assignmentGroupSysId(),
                remote.assignedToSysId(),
                remote.majorIncidentState(),
                remote.majorIncidentNumber(),
                remote.linkedProblemSysId());
    }

    /**
     * Updates Major Incident linkage fields in ServiceNow from major-incident-service and records the sync.
     *
     * @param sysIdOrNumber ServiceNow {@code sys_id} or incident number
     * @param request Major Incident state, commander, and impact summary update
     * @param caller authenticated service or user claims
     */
    public void linkMajorIncident(String sysIdOrNumber, MajorIncidentLinkRequest request, JwtClaims caller) {
        ServiceNowRemoteIncident existing = client.fetchIncident(sysIdOrNumber);
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("u_major_incident_state", request.majorIncidentState());
        if (request.commanderSysId() != null && !request.commanderSysId().isBlank()) {
            patch.put("u_major_commander", request.commanderSysId());
        }
        if (request.impactSummary() != null && !request.impactSummary().isBlank()) {
            patch.put("u_major_impact_summary", request.impactSummary());
        }
        ServiceNowRemoteIncident updated = client.patchIncident(existing.sysId(), patch);
        syncService.recordSynced(updated, ServiceNowSyncService.SOURCE_ICC, caller.userSysId(), "MAJOR_INCIDENT_LINKED");
    }

    /**
     * Maps a remote ServiceNow incident to an {@link IncidentResponse} using any stored {@link IncidentSyncMapping}.
     *
     * @param remote remote ServiceNow incident record
     * @return mapped incident response without caller-specific actions
     */
    public IncidentResponse toResponseWithMapping(ServiceNowRemoteIncident remote) {
        IncidentSyncMapping mapping = mappingRepository.findBySnSysId(remote.sysId()).orElse(null);
        return toResponse(remote, mapping, List.of(), null);
    }

    /**
     * Executes a ServiceNow patch request, logging a sync failure and rethrowing on HTTP or connectivity errors.
     *
     * @param existing current remote incident snapshot
     * @param operation logical operation name for failure logging
     * @param patch field update map
     * @param actorSysId caller user {@code sys_id}
     * @return updated remote incident from ServiceNow
     */
    private ServiceNowRemoteIncident executePatchWithRetryLog(ServiceNowRemoteIncident existing,
                                                             String operation,
                                                             Map<String, Object> patch,
                                                             String actorSysId) {
        try {
            return client.patchIncident(existing.sysId(), patch);
        } catch (ResourceAccessException | RestClientResponseException ex) {
            syncService.recordSyncFailure(existing.number(), existing.sysId(), operation, patch, ex, actorSysId);
            throw ex;
        }
    }

    /**
     * Verifies that the caller is permitted to view the given remote incident.
     *
     * @param remote remote ServiceNow incident
     * @param caller authenticated caller claims
     * @param ref requested incident identifier for error messages
     */
    private void enforceVisible(ServiceNowRemoteIncident remote, JwtClaims caller, String ref) {
        if (caller.isEmployee() && !Objects.equals(remote.callerSysId(), caller.userSysId())) {
            throw new NotFoundException("Incident", ref);
        }
        if (caller.hasRole(Roles.MAJOR_INCIDENT_MANAGER) && !remote.majorIncidentState().isBlank()) {
            return;
        }
        if (caller.isItilEngineer()
                && !caller.belongsToGroupSysId(remote.assignmentGroupSysId())
                && !Objects.equals(remote.callerSysId(), caller.userSysId())
                && !Objects.equals(remote.assignedToSysId(), caller.userSysId())) {
            throw new ForbiddenException("This incident belongs to another group");
        }
    }

    /**
     * Verifies that the caller is an admin or an ITIL engineer belonging to the incident's assignment group.
     *
     * @param remote remote ServiceNow incident
     * @param caller authenticated caller claims
     */
    private void requireCanManage(ServiceNowRemoteIncident remote, JwtClaims caller) {
        if (!caller.hasRole(Roles.ITIL) && !caller.isAdmin()) {
            throw new ForbiddenException("Only ITIL engineers or administrators can modify incidents");
        }
        if (!caller.isAdmin() && !caller.belongsToGroupSysId(remote.assignmentGroupSysId())) {
            throw new ForbiddenException("This incident belongs to another group");
        }
    }

    /**
     * Converts a remote ServiceNow incident, local sync mapping, and SLA list into an API {@link IncidentResponse}.
     *
     * @param remote remote ServiceNow incident record
     * @param mapping optional local sync mapping metadata
     * @param slas attached SLA records
     * @param caller optional caller claims used to compute allowed UI actions
     * @return normalized incident response DTO
     */
    private IncidentResponse toResponse(ServiceNowRemoteIncident remote,
                                        IncidentSyncMapping mapping,
                                        List<SlaInfo> slas,
                                        JwtClaims caller) {
        String normState = ServiceNowClient.toNormalizedStateName(remote.state());
        List<String> allowedActions = computeAllowedActions(remote, normState, caller);
        String categoryValue = blankToNull(remote.categoryValue());
        if (categoryValue == null && remote.category() != null && !remote.category().isBlank()) {
            categoryValue = ServiceNowClient.toServiceNowCategory(remote.category());
        }
        return new IncidentResponse(
                remote.sysId(),
                remote.number(),
                remote.shortDescription(),
                remote.description(),
                remote.category(),
                categoryValue,
                blankToNull(remote.subcategory()),
                blankToNull(remote.subcategoryLabel()),
                parseInt(remote.impact(), 2),
                parseInt(remote.urgency(), 2),
                parseInt(remote.priority(), 3),
                normState,
                remote.stateLabel(),
                remote.callerSysId(),
                remote.callerName(),
                remote.assignmentGroupSysId(),
                remote.assignmentGroupName(),
                remote.assignedToSysId(),
                remote.assignedToName(),
                remote.closeCode().isBlank() ? null : remote.closeCode(),
                remote.closeNotes().isBlank() ? null : remote.closeNotes(),
                remote.majorIncidentState().isBlank() ? null : remote.majorIncidentState(),
                remote.majorIncidentNumber().isBlank() ? null : remote.majorIncidentNumber(),
                remote.majorProposedBySysId().isBlank() ? null : remote.majorProposedBySysId(),
                remote.majorProposedByName().isBlank() ? null : remote.majorProposedByName(),
                remote.majorProposedAt().isBlank() ? null : parseSnUtc(remote.majorProposedAt()),
                remote.majorProposalReason().isBlank() ? null : remote.majorProposalReason(),
                remote.majorRejectionReason().isBlank() ? null : remote.majorRejectionReason(),
                remote.majorReviewedBySysId().isBlank() ? null : remote.majorReviewedBySysId(),
                remote.majorReviewedByName().isBlank() ? null : remote.majorReviewedByName(),
                remote.majorReviewedAt().isBlank() ? null : parseSnUtc(remote.majorReviewedAt()),
                remote.linkedProblemSysId().isBlank() ? null : remote.linkedProblemSysId(),
                remote.linkedProblemNumber().isBlank() ? null : remote.linkedProblemNumber(),
                parseSnUtc(remote.createdOn()),
                parseSnUtc(remote.updatedOn()),
                remote.resolvedAt().isBlank() ? null : parseSnUtc(remote.resolvedAt()),
                remote.closedAt().isBlank() ? null : parseSnUtc(remote.closedAt()),
                mapping != null ? mapping.getSyncStatus() : ServiceNowSyncService.SYNC_SYNCED,
                mapping != null ? mapping.getSyncSource() : ServiceNowSyncService.SOURCE_SERVICENOW,
                mapping != null ? mapping.getSyncError() : null,
                remote.sysId(),
                mapping != null ? mapping.getLastSyncedAt() : LocalDateTime.now(),
                slas,
                allowedActions);
    }

    /**
     * Computes the workflow action tokens permitted for {@code caller} given the incident state and ownership.
     *
     * @param remote remote ServiceNow incident
     * @param normState normalized incident state name
     * @param caller authenticated caller claims, or {@code null}
     * @return list of allowed action names
     */
    private static List<String> computeAllowedActions(ServiceNowRemoteIncident remote, String normState, JwtClaims caller) {
        if (caller == null || caller.isEmployee()) {
            return List.of();
        }
        boolean inAssignedGroup = caller.belongsToGroupSysId(remote.assignmentGroupSysId());
        boolean isAssignedEngineer = !remote.assignedToSysId().isBlank()
                && Objects.equals(remote.assignedToSysId(), caller.userSysId());
        boolean canManage = caller.isAdmin() || (caller.hasRole(Roles.ITIL) && inAssignedGroup);
        boolean isClosedOrCancelled = "CLOSED".equals(normState) || "CANCELLED".equals(normState);

        List<String> actions = new ArrayList<>();
        if (canManage) {
            if (isClosedOrCancelled) {
                actions.add("PULL");
            } else {
                actions.add("COMMENT");
                actions.add("UPDATE");
                actions.add("REASSIGN");
                actions.add("PULL");
                if ("NEW".equals(normState)) {
                    actions.add("ACCEPT");
                }
                if ("NEW".equals(normState) || "IN_PROGRESS".equals(normState) || "ON_HOLD".equals(normState)) {
                    actions.add("RESOLVE");
                }
                if ("RESOLVED".equals(normState)) {
                    actions.add("REOPEN");
                    actions.add("CLOSE");
                }
                if (caller.hasRole(Roles.MAJOR_INCIDENT_MANAGER) && remote.majorIncidentState().isBlank()
                        && "1".equals(remote.priority())) {
                    actions.add("DECLARE_MAJOR");
                }
            }
        }

        if (caller.hasRole(Roles.ITIL)
                && "IN_PROGRESS".equals(normState)
                && remote.majorIncidentState().isBlank()
                && (remote.assignedToSysId().isBlank() || isAssignedEngineer)) {
            actions.add("PROPOSE_MAJOR");
        }

        if (caller.hasRole(Roles.MAJOR_INCIDENT_MANAGER)
                && "PROPOSED".equalsIgnoreCase(remote.majorIncidentState())) {
            if (!Objects.equals(caller.userSysId(), remote.majorProposedBySysId())) {
                actions.add("APPROVE_MAJOR_PROPOSAL");
            }
            actions.add("REJECT_MAJOR_PROPOSAL");
        }
        return actions;
    }

    /**
     * Formats the current UTC instant in ServiceNow's {@code yyyy-MM-dd HH:mm:ss} format.
     *
     * @return current UTC timestamp string
     */
    private static String nowSnUtc() {
        return SN_UTC_FORMATTER.format(Instant.now());
    }

    /**
     * Fetches the assignment directory, falling back to an empty directory if assignment-service is unreachable.
     *
     * @return directory snapshot or empty fallback
     */
    private DirectoryResponse safeDirectory() {
        try {
            return assignmentClient.directory();
        } catch (Exception ignored) {
            return new DirectoryResponse(List.of(), List.of(), null);
        }
    }

    /**
     * Matches a journal author string against directory users by email, full name, or {@code sys_id}.
     *
     * @param directory assignment directory snapshot
     * @param ref author reference string from ServiceNow
     * @return matching directory user or {@code null}
     */
    private static DirectoryUserDto findDirectoryUser(DirectoryResponse directory, String ref) {
        if (ref == null || ref.isBlank() || directory == null || directory.users() == null) {
            return null;
        }
        for (DirectoryUserDto u : directory.users()) {
            if (ref.equalsIgnoreCase(u.email()) || ref.equalsIgnoreCase(u.fullName()) || ref.equals(u.snUserSysId())) {
                return u;
            }
        }
        return null;
    }

    /**
     * Parses a ServiceNow UTC timestamp string into local {@link LocalDateTime}, defaulting to now if blank or invalid.
     *
     * @param snTimestamp ServiceNow UTC timestamp string
     * @return converted local timestamp
     */
    private static LocalDateTime parseSnUtc(String snTimestamp) {
        if (snTimestamp == null || snTimestamp.isBlank()) {
            return LocalDateTime.now();
        }
        try {
            LocalDateTime utc = LocalDateTime.parse(snTimestamp.trim(), SN_LOCAL_UTC);
            return utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        } catch (Exception ignored) {
            return LocalDateTime.now();
        }
    }

    /**
     * Returns the caller's display name, falling back to email when full name is absent.
     *
     * @param caller authenticated caller claims
     * @return human-readable caller display label
     */
    private static String displayCaller(JwtClaims caller) {
        return caller.fullName() != null && !caller.fullName().isBlank() ? caller.fullName() : caller.email();
    }

    /**
     * Resolves a category value or display label to a ServiceNow category code, defaulting to {@code inquiry}.
     *
     * @param rawCategory raw category value or label
     * @return canonical ServiceNow category value
     */
    private String resolveCategorySafe(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            return "inquiry";
        }
        String resolved = client.resolveCategoryValue(rawCategory);
        return (resolved == null || resolved.isBlank()) ? ServiceNowClient.toServiceNowCategory(rawCategory) : resolved;
    }

    /**
     * Validates a subcategory against ServiceNow choices for {@code snCategory} and returns its canonical value.
     *
     * @param snCategory canonical ServiceNow category value
     * @param rawSubcategory requested subcategory value or label
     * @param allowExplicitEmpty whether an empty string should be preserved to clear an existing subcategory
     * @return resolved subcategory value, empty string when clearing, or {@code null}
     * @throws BadRequestException if subcategory is required but missing, or invalid for the category
     */
    private String validateAndResolveSubcategory(String snCategory, String rawSubcategory, boolean allowExplicitEmpty) {
        String trimmed = rawSubcategory == null ? "" : rawSubcategory.trim();
        IncidentSubcategoriesResponse subMeta = client.fetchSubcategories(snCategory);
        if (subMeta == null) {
            return trimmed.isBlank() ? null : trimmed;
        }
        if (trimmed.isBlank()) {
            if (subMeta.required() && !subMeta.subcategories().isEmpty()) {
                throw new BadRequestException("Subcategory is required by ServiceNow for category '" + snCategory + "'");
            }
            return allowExplicitEmpty ? "" : null;
        }
        if (subMeta.subcategories().isEmpty()) {
            throw new BadRequestException("No subcategories are configured in ServiceNow for category '" + snCategory + "'");
        }
        for (ChoiceOption opt : subMeta.subcategories()) {
            if (opt.value().equalsIgnoreCase(trimmed) || opt.label().equalsIgnoreCase(trimmed)) {
                return opt.value();
            }
        }
        throw new BadRequestException("Invalid subcategory '" + trimmed + "' for category '" + snCategory + "'");
    }

    /**
     * Checks whether {@code rawSubcategory} is a valid choice under {@code snCategory}, returning {@code null} otherwise.
     *
     * @param snCategory canonical ServiceNow category value
     * @param rawSubcategory subcategory value or label to test
     * @return matching canonical subcategory value or {@code null}
     */
    private String validateAndResolveSubcategoryIfPresent(String snCategory, String rawSubcategory) {
        String trimmed = rawSubcategory == null ? "" : rawSubcategory.trim();
        if (trimmed.isBlank()) {
            return null;
        }
        IncidentSubcategoriesResponse subMeta = client.fetchSubcategories(snCategory);
        if (subMeta == null || subMeta.subcategories().isEmpty()) {
            return null;
        }
        for (ChoiceOption opt : subMeta.subcategories()) {
            if (opt.value().equalsIgnoreCase(trimmed) || opt.label().equalsIgnoreCase(trimmed)) {
                return opt.value();
            }
        }
        return null;
    }

    /**
     * Converts null or blank strings to {@code null} and trims non-blank strings.
     *
     * @param value input string
     * @return trimmed string or {@code null}
     */
    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    /**
     * Parses an integer from text, returning {@code fallback} if parsing fails.
     *
     * @param text numeric string
     * @param fallback default value returned on error
     * @return parsed integer or fallback
     */
    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }
}
