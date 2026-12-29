package com.icc.assignment.dto;

import java.util.List;

/** Compact user summary used in directory listing endpoints. */
public record UserSummaryResponse(
        String id,
        String fullName,
        String email,
        String groupSysId,
        String group,
        List<String> groups) {
}
