package com.icc.common.web;

import com.icc.common.correlation.CorrelationIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Servlet filter that ensures every request carries a correlation ID and propagates it via SLF4J MDC.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    /**
     * Extracts or generates a correlation ID, binds it to MDC and response headers, wraps the request, and clears MDC afterward.
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String id = request.getHeader(CorrelationIds.HEADER);
        if (id == null || id.isBlank() || id.length() > 64) {
            id = UUID.randomUUID().toString();
        }

        MDC.put(CorrelationIds.MDC_KEY, id);
        response.setHeader(CorrelationIds.HEADER, id);
        try {
            chain.doFilter(new RequestWithCorrelationId(request, id), response);
        } finally {
            MDC.remove(CorrelationIds.MDC_KEY);
        }
    }

    // A request cannot be changed, so this wrapper answers header questions with our id.
    /**
     * Request wrapper exposing the resolved correlation ID through header lookup methods.
     */
    private static class RequestWithCorrelationId extends HttpServletRequestWrapper {

        private final String id;

        /**
         * Wraps the original HTTP request with the resolved correlation ID.
         */
        RequestWithCorrelationId(HttpServletRequest request, String id) {
            super(request);
            this.id = id;
        }

        /**
         * Returns the resolved correlation ID for the correlation header, or delegates to the wrapped request.
         */
        @Override
        public String getHeader(String name) {
            return CorrelationIds.HEADER.equalsIgnoreCase(name) ? id : super.getHeader(name);
        }

        /**
         * Returns a single-element enumeration containing the correlation ID for the correlation header, or delegates to the wrapped request.
         */
        @Override
        public Enumeration<String> getHeaders(String name) {
            return CorrelationIds.HEADER.equalsIgnoreCase(name)
                    ? Collections.enumeration(List.of(id))
                    : super.getHeaders(name);
        }

        /**
         * Returns all wrapped request header names including the correlation ID header without case-insensitive duplicates.
         */
        @Override
        public Enumeration<String> getHeaderNames() {
            Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            names.addAll(Collections.list(super.getHeaderNames()));
            names.add(CorrelationIds.HEADER);
            return Collections.enumeration(names);
        }
    }
}
