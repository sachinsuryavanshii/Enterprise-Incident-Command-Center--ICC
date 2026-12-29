package com.icc.common.error;

/**
 * Exception indicating a requested resource could not be found (HTTP 404).
 */
public class NotFoundException extends ApiException {

    /**
     * Creates a not-found exception formatted with the resource type and identifier.
     */
    public NotFoundException(String what, Object id) {
        super(ErrorCode.NOT_FOUND, what + " " + id + " not found");
    }

    /**
     * Creates a not-found exception with the specified detail message.
     */
    public NotFoundException(String message) {
        super(ErrorCode.NOT_FOUND, message);
    }
}
