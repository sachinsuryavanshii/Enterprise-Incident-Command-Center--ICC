package com.icc.rca.dto;

import java.util.List;

/** Composite Problem response including linked incidents, corrective actions, and comments. */
public record ProblemDetailResponse(
        ProblemResponse problem,
        List<LinkedIncidentSummary> incidents,
        List<ActionResponse> actions,
        List<ProblemCommentResponse> comments) {

    /** Summary of an incident linked to a Problem record. */
    public record LinkedIncidentSummary(
            String snSysId,
            String number,
            String shortDescription,
            String state,
            String majorIncidentState,
            String majorIncidentNumber) {
    }
}
