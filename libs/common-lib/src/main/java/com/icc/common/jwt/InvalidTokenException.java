package com.icc.common.jwt;

/**
 * Exception thrown when a JWT fails signature verification, is expired, or lacks required claims.
 */
public class InvalidTokenException extends RuntimeException {

    /**
     * Creates an invalid-token exception with the specified detail message.
     */
    public InvalidTokenException(String message) {
        super(message);
    }

    /**
     * Creates an invalid-token exception with the specified detail message and underlying cause.
     */
    public InvalidTokenException(String message, Throwable cause) {
        super(message, cause);
    }
}
