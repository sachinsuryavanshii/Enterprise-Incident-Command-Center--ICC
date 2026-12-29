package com.icc.incident.repository;

import com.icc.incident.entity.IncidentSyncMapping;
import com.icc.incident.entity.SyncCursor;
import com.icc.incident.entity.SyncErrorLog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** JPA slice tests verifying queries and entity state updates for sync mapping, cursor, and error repositories. */
@DataJpaTest
@ActiveProfiles("test")
@ContextConfiguration(classes = IncidentRepositoryTest.JpaSliceConfig.class)
class IncidentRepositoryTest {

    /** Minimal Spring Boot JPA configuration restricted to incident sync entities and repositories. */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan("com.icc.incident.entity")
    @EnableJpaRepositories("com.icc.incident.repository")
    static class JpaSliceConfig {
    }

    @Autowired
    private IncidentSyncMappingRepository mappingRepository;

    @Autowired
    private SyncCursorRepository cursorRepository;

    @Autowired
    private SyncErrorLogRepository errorLogRepository;

    /** Verifies sync mapping lookups, cursor updates, and unresolved error log ordering queries. */
    @Test
    void queriesSyncMappingsCursorsAndErrorLogsProperly() {
        IncidentSyncMapping m1 = mappingRepository.saveAndFlush(new IncidentSyncMapping(
                "INC00101", "sn-101", "SYNCED", "icc", LocalDateTime.now(), "2026-12-01 09:00:00", "cid-1"));
        IncidentSyncMapping m2 = new IncidentSyncMapping(
                "INC00102", "sn-102", "SYNC_FAILED", "icc", LocalDateTime.now(), "2026-12-01 09:05:00", "cid-2");
        m2.setSyncRetryCount(2);
        mappingRepository.saveAndFlush(m2);

        assertThat(mappingRepository.findBySnSysId("sn-101")).isPresent();
        assertThat(mappingRepository.findByIncidentNumber("INC00102")).isPresent();
        assertThat(mappingRepository.findBySnSysIdIn(List.of("sn-101", "sn-102"))).hasSize(2);
        assertThat(mappingRepository.findBySyncStatusAndSyncRetryCountLessThan("SYNC_FAILED", 5))
                .extracting(IncidentSyncMapping::getIncidentNumber)
                .containsExactly("INC00102");
        assertThat(mappingRepository.findBySyncStatusAndSyncRetryCountLessThan("SYNC_FAILED", 2)).isEmpty();
        assertThat(m1.getId()).isNotNull();

        SyncCursor cursor = cursorRepository.saveAndFlush(new SyncCursor("incident_sys_updated_on", "2026-12-01 09:00:00"));
        cursor.updateValue("2026-12-01 09:15:00");
        cursorRepository.saveAndFlush(cursor);
        assertThat(cursorRepository.findById("incident_sys_updated_on").orElseThrow().getCursorValue())
                .isEqualTo("2026-12-01 09:15:00");

        SyncErrorLog err = errorLogRepository.saveAndFlush(
                new SyncErrorLog("INCIDENT", "INC00102", "sn-102", "UPDATE", "{}", "SN timeout"));
        err.markAttemptFailed("Retry 1 failed");
        errorLogRepository.saveAndFlush(err);
        assertThat(errorLogRepository.findByResolvedFalseAndRetryCountLessThanOrderByIdAsc(3)).hasSize(1);

        err.markResolved();
        errorLogRepository.saveAndFlush(err);
        assertThat(errorLogRepository.findByResolvedFalseAndRetryCountLessThanOrderByIdAsc(3)).isEmpty();
    }
}
