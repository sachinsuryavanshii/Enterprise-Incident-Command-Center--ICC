package com.icc.common.feign;

import com.icc.common.web.GlobalExceptionHandler;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FeignExceptionHandlerTest {

    private MockMvc mockMvc;

    /**
     * Sets up standalone MockMvc with both {@link GlobalExceptionHandler} and {@link FeignExceptionHandler}.
     */
    @BeforeEach
    void setUp() {
        // Both advices are registered, as in a real service: the Feign one must win over the catch-all.
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler(), new FeignExceptionHandler())
                .build();
    }

    /**
     * Verifies a downstream 404 {@link FeignException} maps to HTTP 404 NOT_FOUND.
     */
    @Test
    void downstream404_becomes404() throws Exception {
        mockMvc.perform(get("/test/feign/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    /**
     * Verifies a downstream 409 {@link FeignException} maps to HTTP 409 CONFLICT.
     */
    @Test
    void downstream409_becomes409() throws Exception {
        mockMvc.perform(get("/test/feign/409"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    /**
     * Verifies a downstream 500 {@link FeignException} maps to HTTP 503 SERVICE_UNAVAILABLE.
     */
    @Test
    void downstream500_becomes503_notA500() throws Exception {
        mockMvc.perform(get("/test/feign/500"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    /**
     * Verifies an open circuit breaker exception maps to HTTP 503 SERVICE_UNAVAILABLE.
     */
    @Test
    void openCircuitBreaker_becomes503_notA500() throws Exception {
        mockMvc.perform(get("/test/open-circuit"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    @RestController
    public static class TestController {

        /**
         * Simulates an open Feign circuit breaker by throwing {@link NoFallbackAvailableException}.
         */
        @GetMapping("/test/open-circuit")
        public String openCircuit() {
            throw new NoFallbackAvailableException("No fallback available.", new IllegalStateException("open"));
        }

        /**
         * Simulates a downstream Feign error response with the given HTTP status code.
         */
        @GetMapping("/test/feign/{status}")
        public String fail(@PathVariable("status") int status) {
            Request request = Request.create(Request.HttpMethod.GET, "http://other-service/x", Map.of(),
                    null, StandardCharsets.UTF_8, new RequestTemplate());
            Response response = Response.builder().status(status).reason("reason").request(request)
                    .headers(Map.of()).build();
            throw FeignException.errorStatus("OtherClient#call", response);
        }
    }
}
