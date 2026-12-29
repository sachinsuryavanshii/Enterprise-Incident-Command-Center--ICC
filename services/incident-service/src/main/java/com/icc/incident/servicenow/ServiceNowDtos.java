package com.icc.incident.servicenow;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.List;

/**
 * Container class holding ServiceNow REST API, webhook, and synchronization DTO records.
 */
public final class ServiceNowDtos {

    /** Prevents instantiation of DTO holder class. */
    private ServiceNowDtos() {
    }

    /** Current ServiceNow integration status and configuration summary. */
    public record ServiceNowStatusResponse(
            boolean enabled,
            boolean mockMode,
            String instanceUrl,
            String authMode,
            boolean credentialsConfigured) {
    }

    /** Result of testing connectivity to the ServiceNow Table API. */
    public record ServiceNowConnectionTestResponse(
            boolean connected,
            boolean mockMode,
            String instanceUrl,
            String authMode,
            long latencyMs,
            int sampleCount,
            String message) {
    }

    /** Normalized representation of an incident record returned by ServiceNow REST APIs. */
    public record ServiceNowRemoteIncident(
            String sysId,
            String number,
            String shortDescription,
            String description,
            String state,
            String stateLabel,
            String impact,
            String urgency,
            String priority,
            String category,
            String categoryValue,
            String subcategory,
            String subcategoryLabel,
            String assignmentGroupSysId,
            String assignmentGroupName,
            String assignedToSysId,
            String assignedToName,
            String callerSysId,
            String callerName,
            String closeCode,
            String closeNotes,
            String majorIncidentState,
            String majorIncidentNumber,
            String majorProposedBySysId,
            String majorProposedByName,
            String majorProposedAt,
            String majorProposalReason,
            String majorRejectionReason,
            String majorReviewedBySysId,
            String majorReviewedByName,
            String majorReviewedAt,
            String linkedProblemSysId,
            String linkedProblemNumber,
            String correlationId,
            String createdOn,
            String resolvedAt,
            String closedAt,
            String updatedOn) {
    }

    /** Page of remote ServiceNow incidents paired with the total count from {@code X-Total-Count}. */
    public record PagedRemoteIncidents(
            List<ServiceNowRemoteIncident> items,
            long totalCount) {
    }

    /** ServiceNow {@code task_sla} record representing an attached SLA and its breach status. */
    public record ServiceNowSlaRecord(
            String sysId,
            String slaName,
            String stage,
            String percentage,
            String plannedEndTime,
            boolean breached) {
    }

    /** ServiceNow {@code sys_journal_field} entry representing a comment or work note. */
    public record ServiceNowJournalEntry(
            String sysId,
            String elementId,
            String element,
            String value,
            String createdBy,
            String createdOn) {
    }

    /** Compact summary returned for a ServiceNow record synchronization operation. */
    public record ServiceNowSyncResult(
            String sysId,
            String number,
            String state,
            String updatedOn) {
    }

    /** Inbound webhook payload emitted by ServiceNow business rules when an incident changes. */
    public record ServiceNowWebhookPayload(
            @JsonAlias("sys_id") String sysId,
            String number,
            @JsonAlias("short_description") String shortDescription,
            String description,
            String state,
            String impact,
            String urgency,
            String priority,
            String category,
            String subcategory,
            @JsonAlias("assignment_group") String assignmentGroup,
            @JsonAlias("assigned_to") String assignedTo,
            @JsonAlias("caller_id") String callerId,
            @JsonAlias("close_code") String closeCode,
            @JsonAlias("close_notes") String closeNotes,
            @JsonAlias("correlation_id") String correlationId,
            @JsonAlias("sys_updated_on") String sysUpdatedOn,
            String comments,
            @JsonAlias("work_notes") String workNotes,
            @JsonAlias("comment_sys_id") String commentSysId,
            @JsonAlias("comment_author") String commentAuthor) {
    }

    /** Summary metrics from a ServiceNow poll-and-retry synchronization cycle. */
    public record ServiceNowSyncCycleResponse(
            int polledCount,
            int updatedCount,
            int createdCount,
            int retriedCount,
            List<String> syncedNumbers) {
    }
}
