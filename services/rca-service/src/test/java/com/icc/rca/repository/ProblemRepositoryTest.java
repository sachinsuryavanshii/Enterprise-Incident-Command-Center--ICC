package com.icc.rca.repository;

import com.icc.rca.entity.ProblemSyncMapping;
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

/** JPA slice tests for {@link ProblemSyncMappingRepository}. */
@DataJpaTest
@ActiveProfiles("test")
@ContextConfiguration(classes = ProblemRepositoryTest.JpaSliceConfig.class)
class ProblemRepositoryTest {

    /** Minimal JPA configuration scanning only Problem entities and repositories. */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan("com.icc.rca.entity")
    @EnableJpaRepositories("com.icc.rca.repository")
    static class JpaSliceConfig {
    }

    @Autowired
    private ProblemSyncMappingRepository repository;

    /** Verifies lookup queries by ServiceNow sys_id, problem number, and sys_id collection. */
    @Test
    void queriesProblemMappingsBySnSysIdNumberAndList() {
        ProblemSyncMapping saved = repository.saveAndFlush(new ProblemSyncMapping(
                "PRB00301", "sn-prb-301", "icc", "2026-12-01 11:00:00"));
        saved.setSyncStatus("SYNCED");
        repository.saveAndFlush(saved);

        assertThat(repository.findBySnSysId("sn-prb-301")).isPresent();
        assertThat(repository.findByProblemNumber("PRB00301")).isPresent();
        assertThat(repository.findBySnSysIdIn(List.of("sn-prb-301", "unknown"))).hasSize(1);
    }
}
