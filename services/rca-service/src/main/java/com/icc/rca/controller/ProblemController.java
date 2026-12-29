package com.icc.rca.controller;

import com.icc.common.audit.AuditEventResponse;
import com.icc.common.audit.AuditService;
import com.icc.common.jwt.JwtClaims;
import com.icc.common.page.PageResponse;
import com.icc.rca.dto.ActionResponse;
import com.icc.rca.dto.AddActionRequest;
import com.icc.rca.dto.ChangeProblemStatusRequest;
import com.icc.rca.dto.CreateProblemRequest;
import com.icc.rca.dto.ProblemCommentRequest;
import com.icc.rca.dto.ProblemCommentResponse;
import com.icc.rca.dto.ProblemDetailResponse;
import com.icc.rca.dto.ProblemMetadataResponse;
import com.icc.rca.dto.ProblemResponse;
import com.icc.rca.dto.SaveRcaRequest;
import com.icc.rca.dto.UpdateActionRequest;
import com.icc.rca.service.ProblemService;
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

import java.util.Map;

/** REST controller for Problem lifecycle, RCA documentation, corrective actions, and sync webhooks. */
@RestController
@RequestMapping("/api/problems")
public class ProblemController {

    private static final String PROBLEM_MANAGER = "hasRole('problem_manager')";
    private static final String RCA_VIEW_OR_COMMENT = "hasAnyRole('problem_manager', 'itil')";
    private static final String ADMIN = "hasAuthority('GROUP_Administration_ICC')";

    private final ProblemService service;
    private final AuditService auditService;

    /** Creates the controller with Problem orchestration and audit services. */
    public ProblemController(ProblemService service, AuditService auditService) {
        this.service = service;
        this.auditService = auditService;
    }

    /** Creates a new Problem in ServiceNow and links the specified incidents. */
    @PostMapping
    @PreAuthorize(PROBLEM_MANAGER)
    @ResponseStatus(HttpStatus.CREATED)
    public ProblemResponse create(@Valid @RequestBody CreateProblemRequest request,
                                  @AuthenticationPrincipal JwtClaims caller) {
        return service.create(request, caller);
    }

    /** Lists Problems from ServiceNow with optional status filtering and pagination. */
    @GetMapping
    @PreAuthorize(RCA_VIEW_OR_COMMENT)
    public PageResponse<ProblemResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.list(status, page, size);
    }

    /** Returns Problem states, task states, and root cause categories from ServiceNow. */
    @GetMapping("/metadata")
    @PreAuthorize(RCA_VIEW_OR_COMMENT)
    public ProblemMetadataResponse metadata() {
        return service.metadata();
    }

    /** Lists audit trail events for Problem and RCA actions; requires admin group authority. */
    @GetMapping("/audit")
    @PreAuthorize(ADMIN)
    public PageResponse<AuditEventResponse> audit(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                  @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return auditService.list(page, size);
    }

    /** Handles ServiceNow webhook notifications to sync updated Problem records. */
    @PostMapping("/servicenow/webhook")
    public ProblemResponse webhook(@RequestBody Map<String, String> payload) {
        String ref = payload.getOrDefault("sys_id", payload.getOrDefault("number", ""));
        return service.processWebhook(ref);
    }

    /** Fetches full Problem details including linked incidents, corrective actions, and comments. */
    @GetMapping("/{id}")
    @PreAuthorize(RCA_VIEW_OR_COMMENT)
    public ProblemDetailResponse get(@PathVariable String id) {
        return service.get(id);
    }

    /** Appends a comment or work note to a non-closed Problem in ServiceNow. */
    @PostMapping("/{id}/comments")
    @PreAuthorize(RCA_VIEW_OR_COMMENT)
    @ResponseStatus(HttpStatus.CREATED)
    public ProblemCommentResponse addComment(@PathVariable String id,
                                             @Valid @RequestBody ProblemCommentRequest request,
                                             @AuthenticationPrincipal JwtClaims caller) {
        return service.addComment(id, request, caller);
    }

    /** Saves root cause analysis, category, and workaround details for an open Problem. */
    @PutMapping("/{id}/rca")
    @PreAuthorize(PROBLEM_MANAGER)
    public ProblemResponse saveRca(@PathVariable String id, @Valid @RequestBody SaveRcaRequest request,
                                   @AuthenticationPrincipal JwtClaims caller) {
        return service.saveRca(id, request, caller);
    }

    /** Creates a corrective action task (problem_task) under an open Problem in ServiceNow. */
    @PostMapping("/{id}/actions")
    @PreAuthorize(RCA_VIEW_OR_COMMENT)
    @ResponseStatus(HttpStatus.CREATED)
    public ActionResponse addAction(@PathVariable String id, @Valid @RequestBody AddActionRequest request,
                                    @AuthenticationPrincipal JwtClaims caller) {
        return service.addAction(id, request, caller);
    }

    /** Transitions the status of an existing corrective action task in ServiceNow. */
    @PatchMapping("/{id}/actions/{actionId}")
    @PreAuthorize(PROBLEM_MANAGER)
    public ActionResponse updateAction(@PathVariable String id, @PathVariable String actionId,
                                       @Valid @RequestBody UpdateActionRequest request,
                                       @AuthenticationPrincipal JwtClaims caller) {
        return service.updateAction(id, actionId, request.status(), caller);
    }

    /** Transitions a Problem's lifecycle state via the ServiceNow problem workflow API. */
    @PatchMapping("/{id}/status")
    @PreAuthorize(PROBLEM_MANAGER)
    public ProblemResponse changeStatus(@PathVariable String id, @Valid @RequestBody ChangeProblemStatusRequest request,
                                        @AuthenticationPrincipal JwtClaims caller) {
        return service.changeStatus(id, request.status(), caller);
    }
}
