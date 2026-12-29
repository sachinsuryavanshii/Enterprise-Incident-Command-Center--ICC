package com.icc.common.feign;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class FeignForwardingConfigTest {

    private final RequestInterceptor interceptor = new FeignForwardingConfig().forwardCallerContext();

    /**
     * Resets Spring request attributes and clears SLF4J MDC after each test.
     */
    @AfterEach
    void clean() {
        RequestContextHolder.resetRequestAttributes();
        MDC.clear();
    }

    /**
     * Binds a mock HTTP request carrying the given Authorization header to {@link RequestContextHolder}.
     */
    private void callerSends(String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", authorization);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /**
     * Verifies the interceptor forwards the caller's Authorization header and MDC correlation ID.
     */
    @Test
    void forwardsTheCallersTokenAndCorrelationId() {
        callerSends("Bearer abc");
        MDC.put("correlationId", "cid-1");
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        assertEquals(List.of("Bearer abc"), List.copyOf(template.headers().get("Authorization")));
        assertEquals(List.of("cid-1"), List.copyOf(template.headers().get("X-Correlation-Id")));
    }

    /**
     * Verifies an explicit Authorization header already on the template is not overwritten.
     */
    @Test
    void anExplicitHeaderIsNotOverwritten() {
        callerSends("Bearer from-request");
        RequestTemplate template = new RequestTemplate();
        template.header("Authorization", "Bearer explicit");

        interceptor.apply(template);

        assertEquals(List.of("Bearer explicit"), List.copyOf(template.headers().get("Authorization")));
    }

    /**
     * Verifies no forwarding headers are added when invoked outside an HTTP request with no MDC correlation ID.
     */
    @Test
    void withoutARequestNothingIsAdded() {
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        assertFalse(template.headers().containsKey("Authorization"));
        assertFalse(template.headers().containsKey("X-Correlation-Id"));
    }
}
