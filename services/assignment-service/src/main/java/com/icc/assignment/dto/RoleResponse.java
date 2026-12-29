package com.icc.assignment.dto;

/** Summary representation of a ServiceNow role. */
public record RoleResponse(
        String id,
        String name,
        String description) {
}
