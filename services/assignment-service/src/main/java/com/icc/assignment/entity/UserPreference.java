package com.icc.assignment.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "user_preference")
public class UserPreference {

    @Id
    private String userSysId;
    private String defaultDashboard;
    private int refreshIntervalSeconds = 10;
    private boolean compactMode;
    private LocalDateTime updatedAt = LocalDateTime.now();

    /** Default JPA constructor. */
    protected UserPreference() {
    }

    /** Creates a user preference entity initialized with the given settings and current timestamp. */
    public UserPreference(String userSysId, String defaultDashboard, int refreshIntervalSeconds, boolean compactMode) {
        this.userSysId = userSysId;
        this.defaultDashboard = defaultDashboard;
        this.refreshIntervalSeconds = refreshIntervalSeconds;
        this.compactMode = compactMode;
        this.updatedAt = LocalDateTime.now();
    }

    /** Returns the ServiceNow user sys_id owning these preferences. */
    public String getUserSysId() {
        return userSysId;
    }

    /** Returns the preferred default dashboard identifier, or null if unset. */
    public String getDefaultDashboard() {
        return defaultDashboard;
    }

    /** Returns the dashboard auto-refresh interval in seconds. */
    public int getRefreshIntervalSeconds() {
        return refreshIntervalSeconds;
    }

    /** Returns whether compact UI mode is enabled. */
    public boolean isCompactMode() {
        return compactMode;
    }

    /** Returns the timestamp of the most recent preference update. */
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    /** Updates dashboard, refresh interval, and compact mode settings and refreshes {@code updatedAt}. */
    public void update(String defaultDashboard, int refreshIntervalSeconds, boolean compactMode) {
        this.defaultDashboard = defaultDashboard;
        this.refreshIntervalSeconds = refreshIntervalSeconds;
        this.compactMode = compactMode;
        this.updatedAt = LocalDateTime.now();
    }
}
