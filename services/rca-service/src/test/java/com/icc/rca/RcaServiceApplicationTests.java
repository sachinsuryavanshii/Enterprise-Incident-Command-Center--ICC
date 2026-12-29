package com.icc.rca;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Smoke test verifying the RCA service Spring context loads under test settings. */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "servicenow.mock-mode=true",
        "JWT_SECRET=rca-context-test-secret-rca-context-12345"
})
class RcaServiceApplicationTests {

    /** Verifies that the application context starts without configuration errors. */
    @Test
    void contextLoads() {
    }
}
