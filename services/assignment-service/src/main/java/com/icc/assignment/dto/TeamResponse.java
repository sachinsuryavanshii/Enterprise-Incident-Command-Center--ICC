package com.icc.assignment.dto;

import java.util.List;

/** Representation of an assignment team or group with its roles and compliance status. */
public record TeamResponse(
        String id,
        String name,
        String description,
        String snGroupSysId,
        List<String> roles,
        boolean supportGroup,
        boolean roleCompliant) {
}
