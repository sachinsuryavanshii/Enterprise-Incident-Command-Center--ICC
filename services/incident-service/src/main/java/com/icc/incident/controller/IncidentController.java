package com.icc.incident.controller;

import com.icc.common.audit.AuditEventResponse;
import com.icc.common.audit.AuditService;
import com.icc.common.jwt.JwtClaims;
import com.icc.common.page.PageResponse;
import com.icc.incident.dto.AddCommentRequest;
import com.icc.incident.dto.ApproveMajorProposalRequest;
import com.icc.incident.dto.CallerSummaryResponse;
import com.icc.incident.dto.CommentResponse;
import com.icc.incident.dto.CreateIncidentRequest;
import com.icc.incident.dto.IncidentDetailResponse;
import com.icc.incident.dto.IncidentMetadataResponse;
import com.icc.incident.dto.IncidentResponse;
import com.icc.incident.dto.IncidentSubcategoriesResponse;
import com.icc.incident.dto.ProposeMajorIncidentRequest;
import com.icc.incident.dto.ReassignRequest;
import com.icc.incident.dto.ReopenRequest;
import com.icc.incident.dto.RejectMajorProposalRequest;
import com.icc.incident.dto.ResolveRequest;
import com.icc.incident.dto.UpdateIncidentRequest;
import com.icc.incident.service.IncidentService;
import com.icc.incident.service.IncidentStatsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing public incident management, workflow actions, metadata,
 * summary metrics, audit logs, and Major Incident proposal endpoints.
 */
@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    private static final String ITIL = "hasRole('itil')";
    private static final String CAN_CREATE = "hasAnyRole('itil', 'catalog')";
    private static final String CAN_READ = "hasAnyRole('itil', 'sn_incident_read')";
    private static final String ADMIN = "hasAuthority('GROUP_Administration_ICC')";
    private static final String MIM = "hasRole('major_incident_manager')";

    private final IncidentService incidentService;
    private final IncidentStatsService statsService;
    private final AuditService auditService;

    /**
     * Creates an incident controller with incident, stats, and audit services.
     *
     * @param incidentService incident orchestration service
     * @param statsService live ServiceNow incident summary service
     * @param auditService audit log query service
     */
    public IncidentController(IncidentService incidentService,
                              IncidentStatsService statsService,
                              AuditService auditService) {
        this.incidentService = incidentService;
        this.statsService = statsService;
        this.auditService = auditService;
    }

    /**
     * Creates a new incident in ServiceNow on behalf of the authenticated caller.
     *
     * @param request validated incident creation payload
     * @param caller authenticated caller claims
     * @return created incident response
     */
    @PostMapping
    @PreAuthorize(CAN_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentResponse create(@Valid @RequestBody CreateIncidentRequest request,
                                   @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.create(request, caller);
    }

    /**
     * Lists incidents from ServiceNow filtered by caller scope, state, category, subcategory, and text query.
     *
     * @param scope visibility scope ({@code mine}, {@code team}, or {@code all})
     * @param state optional state filter
     * @param category optional category filter
     * @param subcategory optional subcategory filter
     * @param q optional search text matching description or number
     * @param page zero-based page index
     * @param size page size (1 to 100)
     * @param caller authenticated caller claims
     * @return paginated incident list
     */
    @GetMapping
    @PreAuthorize(CAN_READ)
    public PageResponse<IncidentResponse> list(
            @RequestParam(defaultValue = "mine") String scope,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String subcategory,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.list(scope, state, category, subcategory, q, page, size, caller);
    }

    /**
     * Returns ServiceNow incident metadata choices including categories, states, close codes, and subcategory requirement.
     *
     * @return incident metadata choices
     */
    @GetMapping("/metadata")
    @PreAuthorize("hasAnyRole('itil', 'sn_incident_read', 'catalog')")
    public IncidentMetadataResponse metadata() {
        return incidentService.metadata();
    }

    /**
     * Returns valid ServiceNow subcategories for the specified incident category.
     *
     * @param category optional category value or label
     * @return subcategory options and requirement flag
     */
    @GetMapping("/subcategories")
    @PreAuthorize("hasAnyRole('itil', 'sn_incident_read', 'catalog')")
    public IncidentSubcategoriesResponse subcategories(@RequestParam(required = false) String category) {
        return incidentService.subcategories(category);
    }

    /**
     * Returns caller-scoped incident dashboard summary counts from live ServiceNow data.
     *
     * @param scope summary scope ({@code mine} or {@code team})
     * @param caller authenticated caller claims
     * @return caller summary metrics
     */
    @GetMapping("/summary")
    @PreAuthorize(CAN_READ)
    public CallerSummaryResponse summary(
            @RequestParam(defaultValue = "mine") String scope,
            @AuthenticationPrincipal JwtClaims caller) {
        return statsService.summaryForCaller(scope, caller);
    }

    /**
     * Returns paginated audit events for ICC administrators.
     *
     * @param page zero-based page index
     * @param size page size (1 to 100)
     * @return paginated audit event responses
     */
    @GetMapping("/audit")
    @PreAuthorize(ADMIN)
    public PageResponse<AuditEventResponse> audit(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                  @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return auditService.list(page, size);
    }

    /**
     * Lists incidents currently awaiting Major Incident Manager review.
     *
     * @param page zero-based page index
     * @param size page size (1 to 100)
     * @param caller authenticated Major Incident Manager claims
     * @return paginated proposed Major Incidents
     */
    @GetMapping("/major-proposals")
    @PreAuthorize(MIM)
    public PageResponse<IncidentResponse> majorProposals(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size,
                                                         @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.listMajorProposals(page, size, caller);
    }

    /**
     * Fetches full incident details, SLAs, and role-filtered comments/work notes.
     *
     * @param id ServiceNow {@code sys_id} or incident number
     * @param caller authenticated caller claims
     * @return detailed incident response
     */
    @GetMapping("/{id}")
    @PreAuthorize(CAN_READ)
    public IncidentDetailResponse get(@PathVariable String id, @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.get(id, caller);
    }

    /**
     * Partially updates an incident in ServiceNow.
     *
     * @param id ServiceNow {@code sys_id} or incident number
     * @param request validated partial update payload
     * @param caller authenticated ITIL caller claims
     * @return updated incident response
     */
    @PatchMapping("/{id}")
    @PreAuthorize(ITIL)
    public IncidentResponse update(@PathVariable String id, @Valid @RequestBody UpdateIncidentRequest request,
                                   @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.update(id, request, caller);
    }

    /**
     * Posts a public comment or internal work note to an incident in ServiceNow.
     *
     * @param id ServiceNow {@code sys_id} or incident number
     * @param request validated comment type and body
     * @param caller authenticated ITIL caller claims
     * @return created comment response
     */
    @PostMapping("/{id}/comments")
    @PreAuthorize(ITIL)
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse addComment(@PathVariable String id, @Valid @RequestBody AddCommentRequest request,
                                      @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.addComment(id, request, caller);
    }

    /**
     * Accepts an incident, setting its state to In Progress and assigning it to the caller.
     *
     * @param id ServiceNow {@code sys_id} or incident number
     * @param caller authenticated ITIL caller claims
     * @return updated incident response
     */
    @PostMapping("/{id}/accept")
    @PreAuthorize(ITIL)
    public IncidentResponse accept(@PathVariable String id, @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.accept(id, caller);
    }

    /**
     * Marks an incident as Resolved with resolution code and notes.
     *
     * @param id ServiceNow {@code sys_id} or incident number
     * @param request validated resolution code and notes
     * @param caller authenticated ITIL caller claims
     * @return updated incident response
     */
    @PostMapping("/{id}/resolve")
    @PreAuthorize(ITIL)
    public IncidentResponse resolve(@PathVariable String id, @Valid @RequestBody ResolveRequest request,
                                    @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.resolve(id, request, caller);
    }

    /**
     * Reopens a Resolved incident back to In Progress with a documented reason.
     *
     * @param number ServiceNow {@code sys_id} or incident number
     * @param request validated reopen reason payload
     * @param caller authenticated ITIL or admin caller claims
     * @return updated incident response
     */
    @PutMapping("/{number}/reopen")
    @PreAuthorize("hasRole('itil') or hasAuthority('GROUP_Administration_ICC')")
    public IncidentResponse reopen(@PathVariable String number, @Valid @RequestBody ReopenRequest request,
                                   @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.reopen(number, request, caller);
    }

    /**
     * Closes a Resolved incident in ServiceNow.
     *
     * @param id ServiceNow {@code sys_id} or incident number
     * @param caller authenticated ITIL caller claims
     * @return updated incident response
     */
    @PostMapping("/{id}/close")
    @PreAuthorize(ITIL)
    public IncidentResponse close(@PathVariable String id, @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.close(id, caller);
    }

    /**
     * Reassigns an incident to another assignment group and clears the individual assignee.
     *
     * @param id ServiceNow {@code sys_id} or incident number
     * @param request validated target assignment group request
     * @param caller authenticated ITIL caller claims
     * @return updated incident response
     */
    @PostMapping("/{id}/reassign")
    @PreAuthorize(ITIL)
    public IncidentResponse reassign(@PathVariable String id, @Valid @RequestBody ReassignRequest request,
                                     @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.reassign(id, request.groupSysId(), caller);
    }

    /**
     * Pulls the latest state of an incident from ServiceNow and refreshes the local sync mapping.
     *
     * @param id ServiceNow {@code sys_id} or incident number
     * @param caller authenticated ITIL caller claims
     * @return refreshed incident response
     */
    @PostMapping("/{id}/pull")
    @PreAuthorize(ITIL)
    public IncidentResponse pull(@PathVariable String id, @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.pullFromServiceNow(id, caller);
    }

    /**
     * Submits an In Progress incident as a candidate for Major Incident declaration.
     *
     * @param number ServiceNow {@code sys_id} or incident number
     * @param request validated business impact justification
     * @param caller authenticated ITIL caller claims
     * @return updated incident response with {@code PROPOSED} Major Incident state
     */
    @PostMapping("/{number}/propose-major")
    @PreAuthorize(ITIL)
    public IncidentResponse proposeMajor(@PathVariable String number,
                                         @Valid @RequestBody ProposeMajorIncidentRequest request,
                                         @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.proposeMajor(number, request, caller);
    }

    /**
     * Approves a pending Major Incident proposal and triggers synchronization with major-incident-service.
     *
     * @param number ServiceNow {@code sys_id} or incident number
     * @param request optional approval comment and commander override
     * @param caller authenticated Major Incident Manager claims
     * @return updated incident response with {@code DECLARED} Major Incident state
     */
    @PostMapping("/{number}/major-proposal/approve")
    @PreAuthorize(MIM)
    public IncidentResponse approveMajorProposal(@PathVariable String number,
                                                 @Valid @RequestBody(required = false) ApproveMajorProposalRequest request,
                                                 @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.approveMajorProposal(number, request, caller);
    }

    /**
     * Rejects a pending Major Incident proposal with a mandatory rejection comment.
     *
     * @param number ServiceNow {@code sys_id} or incident number
     * @param request validated rejection reason payload
     * @param caller authenticated Major Incident Manager claims
     * @return updated incident response
     */
    @PostMapping("/{number}/major-proposal/reject")
    @PreAuthorize(MIM)
    public IncidentResponse rejectMajorProposal(@PathVariable String number,
                                                @Valid @RequestBody RejectMajorProposalRequest request,
                                                @AuthenticationPrincipal JwtClaims caller) {
        return incidentService.rejectMajorProposal(number, request, caller);
    }
}
