package com.icc.assignment.repository;

import com.icc.assignment.entity.AppSetting;
import com.icc.assignment.entity.UserPreference;
import com.icc.common.audit.AuditEvent;
import com.icc.common.audit.AuditEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
@ContextConfiguration(classes = AssignmentRepositoryTest.JpaSliceConfig.class)
class AssignmentRepositoryTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan({"com.icc.assignment.entity", "com.icc.common.audit"})
    @EnableJpaRepositories({"com.icc.assignment.repository", "com.icc.common.audit"})
    static class JpaSliceConfig {
    }

    @Autowired
    private UserPreferenceRepository preferenceRepository;

    @Autowired
    private AppSettingRepository settingRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    /** Verifies JPA persistence and updates for user preferences, app settings, and audit events. */
    @Test
    void persistsAndUpdatesUserPreferencesAppSettingsAndAuditEvents() {
        UserPreference savedPref = preferenceRepository.save(
                new UserPreference("u-priya", "incidents", 15, true));
        assertThat(savedPref.getUpdatedAt()).isNotNull();

        savedPref.update("major-incidents", 30, false);
        preferenceRepository.saveAndFlush(savedPref);

        UserPreference loaded = preferenceRepository.findById("u-priya").orElseThrow();
        assertThat(loaded.getDefaultDashboard()).isEqualTo("major-incidents");
        assertThat(loaded.getRefreshIntervalSeconds()).isEqualTo(30);
        assertThat(loaded.isCompactMode()).isFalse();

        settingRepository.saveAndFlush(new AppSetting("directory.mode", "servicenow"));
        AppSetting setting = settingRepository.findById("directory.mode").orElseThrow();
        assertThat(setting.getSettingValue()).isEqualTo("servicenow");
        assertThat(setting.getUpdatedAt()).isNotNull();

        auditEventRepository.saveAndFlush(
                new AuditEvent("u-priya", "LOGIN_SUCCESS", "USER", "u-priya", "ok", "cid-1"));
        var page = auditEventRepository.findAllByOrderByIdDesc(PageRequest.of(0, 10));
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).getAction()).isEqualTo("LOGIN_SUCCESS");
    }
}
