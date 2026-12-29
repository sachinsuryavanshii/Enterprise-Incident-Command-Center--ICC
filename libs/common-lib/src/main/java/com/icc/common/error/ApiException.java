package com.icc.common.error;

/**
 * Base runtime exception carrying an {@link ErrorCode} for standardized HTTP error responses.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;

    /**
     * Creates an exception with the specified error code and detail message.
     */
    public ApiException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * Returns the {@link ErrorCode} associated with this exception.
     */
    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
