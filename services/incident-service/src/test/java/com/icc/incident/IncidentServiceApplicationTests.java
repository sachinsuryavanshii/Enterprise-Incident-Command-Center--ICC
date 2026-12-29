package com.icc.incident;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Smoke test verifying that the incident service Spring Boot application context starts cleanly. */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "servicenow.mock-mode=true",
        "servicenow.scheduler-enabled=false",
        "JWT_SECRET=incident-context-test-secret-incident-12345"
})
class IncidentServiceApplicationTests {

    /** Verifies that the Spring application context loads without configuration errors. */
    @Test
    void contextLoads() {
    }
}
