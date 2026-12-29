package com.icc.assignment.controller;

import com.icc.assignment.dto.AdminUserResponse;
import com.icc.assignment.dto.DirectoryComplianceResponse;
import com.icc.assignment.dto.RoleResponse;
import com.icc.assignment.dto.TeamResponse;
import com.icc.assignment.service.DirectoryComplianceService;
import com.icc.assignment.service.TeamService;
import com.icc.assignment.service.UserService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasAuthority('GROUP_Administration_ICC')")
public class AdminDirectoryController {

    private final UserService userService;
    private final TeamService teamService;
    private final DirectoryComplianceService complianceService;

    /** Creates the controller with user, team, and directory compliance services. */
    public AdminDirectoryController(UserService userService,
                                    TeamService teamService,
                                    DirectoryComplianceService complianceService) {
        this.userService = userService;
        this.teamService = teamService;
        this.complianceService = complianceService;
    }

    /** Lists all directory users with group, role, and compliance details, optionally refreshing the cache. */
    @GetMapping("/users")
    public List<AdminUserResponse> users(@RequestParam(defaultValue = "false") boolean refresh) {
        return userService.listAdminUsers(refresh);
    }

    /** Lists all directory groups with role mappings and compliance status, optionally refreshing the cache. */
    @GetMapping("/groups")
    public List<TeamResponse> groups(@RequestParam(defaultValue = "false") boolean refresh) {
        return teamService.listTeams(refresh);
    }

    /** Lists all directory roles from ServiceNow, optionally refreshing the cache. */
    @GetMapping("/roles")
    public List<RoleResponse> roles(@RequestParam(defaultValue = "false") boolean refresh) {
        return userService.listRoles(refresh);
    }

    /** Evaluates user-group and group-role RBAC compliance, defaulting to a live directory refresh. */
    @GetMapping("/compliance")
    public DirectoryComplianceResponse compliance(@RequestParam(defaultValue = "true") boolean refresh) {
        return complianceService.evaluate(refresh);
    }
}
