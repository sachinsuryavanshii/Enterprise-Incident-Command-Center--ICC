package com.icc.incident;

import com.icc.common.audit.AuditConfig;
import com.icc.common.config.CommonConfig;
import com.icc.incident.servicenow.ServiceNowProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Spring Boot entry point for the incident service, enabling scheduling, Feign clients,
 * ServiceNow properties binding, and JPA scanning for incident sync and audit entities.
 */
@SpringBootApplication
@EnableScheduling
@Import({CommonConfig.class, AuditConfig.class})
@EnableConfigurationProperties(ServiceNowProperties.class)
@EnableFeignClients(basePackages = "com.icc.incident.client")
@EntityScan({"com.icc.incident.entity", "com.icc.common.audit"})
@EnableJpaRepositories({"com.icc.incident.repository", "com.icc.common.audit"})
public class IncidentServiceApplication {

    /**
     * Launches the incident service Spring Boot application.
     *
     * @param args command-line arguments passed at startup
     */
    public static void main(String[] args) {
        SpringApplication.run(IncidentServiceApplication.class, args);
    }
}
