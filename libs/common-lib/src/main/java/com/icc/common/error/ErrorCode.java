package com.icc.common.error;

import org.springframework.http.HttpStatus;

/**
 * Standardized application error codes mapped to HTTP status codes.
 */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED),
    FORBIDDEN(HttpStatus.FORBIDDEN),
    NOT_FOUND(HttpStatus.NOT_FOUND),
    CONFLICT(HttpStatus.CONFLICT),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;

    /**
     * Associates an HTTP status with the error code.
     */
    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    /**
     * Returns the HTTP status mapped to this error code.
     */
    public HttpStatus getStatus() {
        return status;
    }
}
