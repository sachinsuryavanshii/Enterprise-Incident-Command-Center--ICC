package com.icc.incident.dto;

import jakarta.validation.constraints.NotBlank;

/** Request payload for updating Major Incident linkage fields from major-incident-service. */
public record MajorIncidentLinkRequest(
        @NotBlank String majorIncidentState,
        String commanderSysId,
        String impactSummary) {
}
