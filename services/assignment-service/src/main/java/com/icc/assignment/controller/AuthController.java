package com.icc.assignment.controller;

import com.icc.assignment.dto.LoginRequest;
import com.icc.assignment.dto.LoginResponse;
import com.icc.assignment.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    /** Creates the authentication controller with the authentication service. */
    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /** Authenticates user credentials via ServiceNow and returns a JWT login response. */
    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }
}
