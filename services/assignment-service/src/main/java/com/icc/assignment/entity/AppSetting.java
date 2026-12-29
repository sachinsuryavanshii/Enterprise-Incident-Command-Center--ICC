package com.icc.assignment.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "app_setting")
public class AppSetting {

    @Id
    private String settingKey;
    private String settingValue;
    private LocalDateTime updatedAt = LocalDateTime.now();

    /** Default JPA constructor. */
    protected AppSetting() {
    }

    /** Creates an application setting entry initialized with the current timestamp. */
    public AppSetting(String settingKey, String settingValue) {
        this.settingKey = settingKey;
        this.settingValue = settingValue;
        this.updatedAt = LocalDateTime.now();
    }

    /** Returns the unique setting key. */
    public String getSettingKey() {
        return settingKey;
    }

    /** Returns the stored setting value. */
    public String getSettingValue() {
        return settingValue;
    }

    /** Returns the timestamp when the setting was last created or updated. */
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
