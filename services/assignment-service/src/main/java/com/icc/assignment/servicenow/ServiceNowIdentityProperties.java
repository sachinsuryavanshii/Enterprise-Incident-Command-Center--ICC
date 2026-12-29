package com.icc.assignment.servicenow;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "servicenow")
public class ServiceNowIdentityProperties {

    private boolean enabled = true;
    private boolean mockMode = false;
    private String instanceUrl = "https://dev488052.service-now.com";
    private String username = "admin";
    private String password = "";
    private long cacheTtlSeconds = 60;
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 15000;

    /** Returns whether ServiceNow identity integration is enabled. */
    public boolean isEnabled() {
        return enabled;
    }

    /** Enables or disables ServiceNow identity integration. */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /** Returns whether the client operates using in-memory mock directory data. */
    public boolean isMockMode() {
        return mockMode;
    }

    /** Sets whether the client should use mock directory data instead of live ServiceNow calls. */
    public void setMockMode(boolean mockMode) {
        this.mockMode = mockMode;
    }

    /** Returns the configured ServiceNow instance base URL. */
    public String getInstanceUrl() {
        return instanceUrl;
    }

    /** Sets the ServiceNow instance base URL. */
    public void setInstanceUrl(String instanceUrl) {
        this.instanceUrl = instanceUrl;
    }

    /** Returns the ServiceNow API basic-authentication username. */
    public String getUsername() {
        return username;
    }

    /** Sets the ServiceNow API basic-authentication username. */
    public void setUsername(String username) {
        this.username = username;
    }

    /** Returns the ServiceNow API basic-authentication password. */
    public String getPassword() {
        return password;
    }

    /** Sets the ServiceNow API basic-authentication password. */
    public void setPassword(String password) {
        this.password = password;
    }

    /** Returns the directory snapshot cache time-to-live in seconds. */
    public long getCacheTtlSeconds() {
        return cacheTtlSeconds;
    }

    /** Sets the directory snapshot cache time-to-live in seconds. */
    public void setCacheTtlSeconds(long cacheTtlSeconds) {
        this.cacheTtlSeconds = cacheTtlSeconds;
    }

    /** Returns the HTTP client connection timeout in milliseconds. */
    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    /** Sets the HTTP client connection timeout in milliseconds. */
    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    /** Returns the HTTP client read timeout in milliseconds. */
    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    /** Sets the HTTP client read timeout in milliseconds. */
    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    /** Returns the trimmed ServiceNow base URL without a trailing slash, or an empty string if null. */
    public String normalizedBaseUrl() {
        if (instanceUrl == null) {
            return "";
        }
        String trimmed = instanceUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    /** Returns true when base URL, username, and password are all non-blank. */
    public boolean isCredentialsConfigured() {
        return !normalizedBaseUrl().isBlank()
                && username != null && !username.isBlank()
                && password != null && !password.isBlank();
    }
}
