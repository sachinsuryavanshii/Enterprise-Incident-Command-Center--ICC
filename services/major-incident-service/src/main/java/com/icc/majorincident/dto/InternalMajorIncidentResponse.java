package com.icc.majorincident.dto;

/** Compact Major Incident summary returned across internal service-to-service endpoints. */
public record InternalMajorIncidentResponse(
        String snSysId,
        String incidentNumber,
        String majorIncidentNumber,
        String summary,
        String status) {
}
