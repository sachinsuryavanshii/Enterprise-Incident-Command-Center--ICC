package com.icc.incident.dto;

import jakarta.validation.constraints.Size;

/** Optional approval comment and commander override when approving a Major Incident proposal. */
public record ApproveMajorProposalRequest(
        @Size(max = 1000, message = "Comment must be at most 1000 characters") String comment,
        String commanderSysId) {
}
