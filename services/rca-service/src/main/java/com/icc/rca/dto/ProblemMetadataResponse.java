package com.icc.rca.dto;

import com.icc.rca.dto.ProblemResponse.StatusChoice;

import java.util.List;

/** ServiceNow choice metadata for Problem states, action states, and root cause categories. */
public record ProblemMetadataResponse(
        List<StatusChoice> problemStates,
        List<StatusChoice> actionStates,
        List<StatusChoice> rootCauseCategories) {
}
