package com.icc.common.jwt;

import java.util.List;

/**
 * Verified JWT claims sourced from ServiceNow identities, groups, and roles.
 * Represents users and groups exclusively via ServiceNow sys_ids and names.
 */
public record JwtClaims(
        String userSysId,
        String email,
        String fullName,
        String group,
        String groupSysId,
        List<String> groups,
        List<String> groupSysIds,
        List<String> roles
) {
    /**
     * Normalizes null group and role collections to immutable empty lists.
     */
    public JwtClaims {
        groups = groups == null ? List.of() : List.copyOf(groups);
        groupSysIds = groupSysIds == null ? List.of() : List.copyOf(groupSysIds);
        roles = roles == null ? List.of() : List.copyOf(roles);
    }

    /**
     * Returns the user's ServiceNow sys_id.
     */
    public String userId() {
        return userSysId;
    }

    /**
     * Returns the user's email address.
     */
    public String username() {
        return email;
    }

    /**
     * Returns {@code true} if the user holds the given role (case-insensitive).
     */
    public boolean hasRole(String roleName) {
        return roleName != null && roles.stream().anyMatch(r -> r.equalsIgnoreCase(roleName));
    }

    /**
     * Returns {@code true} if the user holds any of the specified roles.
     */
    public boolean hasAnyRole(String... roleNames) {
        if (roleNames == null) {
            return false;
        }
        for (String roleName : roleNames) {
            if (hasRole(roleName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns {@code true} if the user belongs to the named group (case-insensitive).
     */
    public boolean inGroup(String groupName) {
        if (groupName == null) {
            return false;
        }
        if (group != null && group.equalsIgnoreCase(groupName)) {
            return true;
        }
        return groups.stream().anyMatch(g -> g.equalsIgnoreCase(groupName));
    }

    /**
     * Returns {@code true} if the user belongs to the group identified by the given ServiceNow sys_id.
     */
    public boolean belongsToGroupSysId(String snGroupSysId) {
        if (snGroupSysId == null || snGroupSysId.isBlank()) {
            return false;
        }
        if (groupSysId != null && groupSysId.equalsIgnoreCase(snGroupSysId)) {
            return true;
        }
        return groupSysIds.stream().anyMatch(id -> id.equalsIgnoreCase(snGroupSysId));
    }

    /**
     * Returns {@code true} if the user belongs to the group matching the given sys_id or name.
     */
    public boolean belongsToGroup(String groupSysIdOrName) {
        return belongsToGroupSysId(groupSysIdOrName) || inGroup(groupSysIdOrName);
    }

    /**
     * Returns {@code true} if the user belongs to {@code Administration_ICC} or holds all three management roles.
     */
    public boolean isAdmin() {
        return inGroup(Roles.GROUP_ADMINISTRATION_ICC)
                || (hasRole(Roles.ITIL)
                && hasRole(Roles.MAJOR_INCIDENT_MANAGER)
                && hasRole(Roles.PROBLEM_MANAGER));
    }

    /**
     * Returns {@code true} if the user has the {@code itil} role and is not an administrator.
     */
    public boolean isItilEngineer() {
        return hasRole(Roles.ITIL) && !isAdmin();
    }

    /**
     * Returns {@code true} if the user does not hold the {@code itil} role.
     */
    public boolean isEmployee() {
        return !hasRole(Roles.ITIL);
    }
}
