package com.icc.rca;

import com.icc.common.audit.AuditConfig;
import com.icc.common.config.CommonConfig;
import com.icc.rca.servicenow.ServiceNowProblemProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Spring Boot entry point for the Problem and Root Cause Analysis (RCA) service. */
@SpringBootApplication
@EnableScheduling
@Import({CommonConfig.class, AuditConfig.class})
@EnableConfigurationProperties(ServiceNowProblemProperties.class)
@EnableFeignClients(basePackages = "com.icc.rca.client")
@EntityScan({"com.icc.rca.entity", "com.icc.common.audit"})
@EnableJpaRepositories({"com.icc.rca.repository", "com.icc.common.audit"})
public class RcaServiceApplication {

    /** Starts the RCA Service Spring Boot application context. */
    public static void main(String[] args) {
        SpringApplication.run(RcaServiceApplication.class, args);
    }
}
