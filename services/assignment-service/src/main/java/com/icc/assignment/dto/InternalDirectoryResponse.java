package com.icc.assignment.dto;

import java.time.Instant;
import java.util.List;

/** Internal directory snapshot containing synchronized users, groups, and sync timestamp. */
public record InternalDirectoryResponse(
        List<InternalUserDto> users,
        List<InternalGroupDto> groups,
        Instant syncedAt) {

    /** Internal user representation with group and role memberships for service-to-service lookups. */
    public record InternalUserDto(
            String snUserSysId,
            String fullName,
            String email,
            String primaryGroupSysId,
            String primaryGroupName,
            List<String> groups,
            List<String> groupSysIds,
            List<String> roles) {
    }

    /** Internal group representation with assigned roles and support-group indicator. */
    public record InternalGroupDto(
            String snGroupSysId,
            String name,
            List<String> roles,
            boolean supportGroup) {
    }
}
