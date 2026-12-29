package com.icc.assignment.dto;

import java.time.Instant;
import java.util.List;

/** Report detailing user-group and group-role RBAC compliance across the identity directory. */
public record DirectoryComplianceResponse(
        boolean compliant,
        int checkedUsers,
        int checkedGroups,
        List<String> usersWithoutGroup,
        List<String> groupsWithoutRole,
        String source,
        Instant checkedAt) {
}
