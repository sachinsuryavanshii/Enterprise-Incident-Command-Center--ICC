package com.icc.common.security;

import java.io.IOException;

import org.slf4j.MDC;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.icc.common.correlation.CorrelationIds;
import com.icc.common.error.ErrorCode;
import com.icc.common.error.ErrorResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Writes standardized JSON {@link ErrorResponse} payloads directly to HTTP servlet responses.
 */
public class ErrorResponseWriter {

    private final ObjectMapper objectMapper;

    /**
     * Creates a writer backed by the given Jackson {@link ObjectMapper}.
     */
    public ErrorResponseWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Sets the HTTP status and JSON content type on the response and serializes an {@link ErrorResponse}.
     */
    public void write(HttpServletRequest request, HttpServletResponse response,
                      ErrorCode code, String message) throws IOException {
        ErrorResponse body = ErrorResponse.of(code, message, request.getRequestURI(),
                MDC.get(CorrelationIds.MDC_KEY));
        response.setStatus(code.getStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), body);
    }
}
