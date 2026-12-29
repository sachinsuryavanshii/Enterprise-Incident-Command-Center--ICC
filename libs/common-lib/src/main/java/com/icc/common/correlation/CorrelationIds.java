package com.icc.common.correlation;

/**
 * Constants for the HTTP correlation ID header and SLF4J MDC key.
 */
public final class CorrelationIds {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    /**
     * Prevents instantiation of this utility constants class.
     */
    private CorrelationIds() {
    }
}
