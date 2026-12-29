package com.icc.assignment.dto;

/** Authentication response containing the issued JWT, token type, expiration, and user profile. */
public record LoginResponse(String token, String tokenType, long expiresInSeconds, UserResponse user) {
}
