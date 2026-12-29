package com.icc.majorincident;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Smoke test verifying the Major Incident service Spring context starts under test settings. */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "servicenow.mock-mode=true",
        "JWT_SECRET=major-incident-context-test-secret-12345"
})
class MajorIncidentServiceApplicationTests {

    /** Verifies that the application context loads without configuration errors. */
    @Test
    void contextLoads() {
    }
}
