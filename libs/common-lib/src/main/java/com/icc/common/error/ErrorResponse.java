package com.icc.common.error;

import java.time.Instant;

/**
 * Standard JSON error payload returned by all ICC services on failure.
 */
public record ErrorResponse(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        String correlationId) {

    /**
     * Builds an {@link ErrorResponse} stamped with the current instant and HTTP status from the given error code.
     */
    public static ErrorResponse of(ErrorCode code, String message, String path, String correlationId) {
        return new ErrorResponse(Instant.now(), code.getStatus().value(), code.name(), message, path, correlationId);
    }
}
