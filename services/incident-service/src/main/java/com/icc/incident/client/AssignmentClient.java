package com.icc.incident.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.Instant;
import java.util.List;

/**
 * Feign client for fetching user and support group directory metadata from assignment-service.
 */
@FeignClient(name = "assignment-service")
public interface AssignmentClient {

    /**
     * Retrieves the synchronized user and support group directory from assignment-service.
     *
     * @return the directory snapshot containing users, groups, and sync timestamp
     */
    @GetMapping("/internal/assignment/directory")
    DirectoryResponse directory();

    /**
     * Retrieves all support teams configured in assignment-service.
     *
     * @return list of team DTOs
     */
    @GetMapping("/api/teams")
    List<TeamDto> teams();

    /** Support team summary returned by assignment-service. */
    record TeamDto(String id, String name, String description, String snGroupSysId,
                   List<String> roles, boolean supportGroup, boolean roleCompliant) {
    }

    /** Directory snapshot combining users, groups, and last sync timestamp. */
    record DirectoryResponse(List<DirectoryUserDto> users, List<DirectoryGroupDto> groups, Instant syncedAt) {
    }

    /** User entry in the assignment directory with group memberships and roles. */
    record DirectoryUserDto(String snUserSysId, String fullName, String email, String primaryGroupSysId,
                            String primaryGroupName, List<String> groups, List<String> groupSysIds, List<String> roles) {
    }

    /** Group entry in the assignment directory with ServiceNow roles and support flag. */
    record DirectoryGroupDto(String snGroupSysId, String name, List<String> roles, boolean supportGroup) {
    }
}
