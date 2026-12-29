package com.icc.assignment.controller;

import com.icc.assignment.dto.InternalDirectoryResponse;
import com.icc.assignment.service.UserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Service-to-service ServiceNow identity directory lookup. */
@RestController
@RequestMapping("/internal/assignment")
public class InternalAssignmentController {

    private final UserService userService;

    /** Creates the internal directory controller with the user service. */
    public InternalAssignmentController(UserService userService) {
        this.userService = userService;
    }

    /** Returns the cached ServiceNow users and groups snapshot for internal service consumption. */
    @GetMapping("/directory")
    public InternalDirectoryResponse directory() {
        return userService.directory();
    }
}
