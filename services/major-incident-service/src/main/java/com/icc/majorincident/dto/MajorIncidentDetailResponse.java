package com.icc.majorincident.dto;

import java.util.List;

/** Composite Major Incident response including its war-room timeline entries. */
public record MajorIncidentDetailResponse(MajorIncidentResponse majorIncident, List<TimelineEntryResponse> timeline) {
}
