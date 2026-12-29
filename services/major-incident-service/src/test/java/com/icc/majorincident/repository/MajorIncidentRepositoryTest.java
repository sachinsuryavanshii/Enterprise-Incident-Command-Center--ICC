package com.icc.majorincident.repository;

import com.icc.majorincident.entity.MajorIncidentSyncMapping;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** JPA slice tests for {@link MajorIncidentSyncMappingRepository}. */
@DataJpaTest
@ActiveProfiles("test")
@ContextConfiguration(classes = MajorIncidentRepositoryTest.JpaSliceConfig.class)
class MajorIncidentRepositoryTest {

    /** Minimal JPA configuration scanning only Major Incident entities and repositories. */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan("com.icc.majorincident.entity")
    @EnableJpaRepositories("com.icc.majorincident.repository")
    static class JpaSliceConfig {
    }

    @Autowired
    private MajorIncidentSyncMappingRepository repository;

    /** Verifies lookup queries by ServiceNow sys_id, incident number, and sys_id collection. */
    @Test
    void queriesMappingsBySnSysIdIncidentNumberAndSysIdList() {
        MajorIncidentSyncMapping saved = repository.saveAndFlush(new MajorIncidentSyncMapping(
                "INC00201", "sn-mi-201", "icc", "2026-12-01 10:00:00"));
        saved.setSyncStatus("SYNCED");
        repository.saveAndFlush(saved);

        assertThat(repository.findBySnSysId("sn-mi-201")).isPresent();
        assertThat(repository.findByIncidentNumber("INC00201")).isPresent();
        assertThat(repository.findBySnSysIdIn(List.of("sn-mi-201", "missing"))).hasSize(1);
    }
}
