package com.icc.assignment.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.time.LocalDateTime;

/** User interface preference settings and last update timestamp for a user. */
public record UserPreferenceResponse(
        String userSysId,
        String defaultDashboard,
        int refreshIntervalSeconds,
        boolean compactMode,
        LocalDateTime updatedAt) {

    /** Request payload for partially updating a user's dashboard and refresh preferences. */
    public record UpdatePreferenceRequest(
            String defaultDashboard,
            @Min(5) @Max(300) Integer refreshIntervalSeconds,
            Boolean compactMode) {
    }
}
