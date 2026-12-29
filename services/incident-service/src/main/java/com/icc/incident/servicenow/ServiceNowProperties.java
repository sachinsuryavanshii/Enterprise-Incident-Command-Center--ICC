package com.icc.incident.servicenow;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties bound under the {@code servicenow} prefix controlling
 * ServiceNow REST connectivity, mock mode, scheduler intervals, retries, and webhooks.
 */
@ConfigurationProperties(prefix = "servicenow")
public class ServiceNowProperties {

    private boolean enabled = true;
    private boolean mockMode = false;
    private String instanceUrl = "";
    private String username = "";
    private String password = "";
    private String authMode = "Basic";
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 10000;
    private boolean sendNumberOnCreate = true;
    private boolean schedulerEnabled = false;
    private long pollIntervalMs = 15000;
    private long retryIntervalMs = 30000;
    private int maxRetries = 5;
    private String webhookSecret = "";

    /**
     * Returns whether ServiceNow integration is enabled.
     *
     * @return {@code true} if enabled
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Enables or disables ServiceNow integration.
     *
     * @param enabled integration enabled flag
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * Returns whether mock mode is enabled instead of live ServiceNow HTTP calls.
     *
     * @return {@code true} if mock mode is active
     */
    public boolean isMockMode() {
        return mockMode;
    }

    /**
     * Sets whether mock mode is active.
     *
     * @param mockMode mock mode flag
     */
    public void setMockMode(boolean mockMode) {
        this.mockMode = mockMode;
    }

    /**
     * Returns the configured ServiceNow instance base URL.
     *
     * @return ServiceNow instance URL
     */
    public String getInstanceUrl() {
        return instanceUrl;
    }

    /**
     * Sets the ServiceNow instance base URL.
     *
     * @param instanceUrl ServiceNow instance URL
     */
    public void setInstanceUrl(String instanceUrl) {
        this.instanceUrl = instanceUrl;
    }

    /**
     * Returns the ServiceNow API username.
     *
     * @return API username
     */
    public String getUsername() {
        return username;
    }

    /**
     * Sets the ServiceNow API username.
     *
     * @param username API username
     */
    public void setUsername(String username) {
        this.username = username;
    }

    /**
     * Returns the ServiceNow API password.
     *
     * @return API password
     */
    public String getPassword() {
        return password;
    }

    /**
     * Sets the ServiceNow API password.
     *
     * @param password API password
     */
    public void setPassword(String password) {
        this.password = password;
    }

    /**
     * Returns the authentication mode label configured for ServiceNow requests.
     *
     * @return auth mode (e.g., {@code Basic})
     */
    public String getAuthMode() {
        return authMode;
    }

    /**
     * Sets the authentication mode label for ServiceNow requests.
     *
     * @param authMode auth mode label
     */
    public void setAuthMode(String authMode) {
        this.authMode = authMode;
    }

    /**
     * Returns the HTTP connect timeout in milliseconds.
     *
     * @return connect timeout in ms
     */
    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    /**
     * Sets the HTTP connect timeout in milliseconds.
     *
     * @param connectTimeoutMs connect timeout in ms
     */
    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    /**
     * Returns the HTTP read timeout in milliseconds.
     *
     * @return read timeout in ms
     */
    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    /**
     * Sets the HTTP read timeout in milliseconds.
     *
     * @param readTimeoutMs read timeout in ms
     */
    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    /**
     * Returns whether an incident number should be sent when creating incidents in ServiceNow.
     *
     * @return {@code true} if number is sent on create
     */
    public boolean isSendNumberOnCreate() {
        return sendNumberOnCreate;
    }

    /**
     * Sets whether an incident number should be sent when creating incidents in ServiceNow.
     *
     * @param sendNumberOnCreate send number flag
     */
    public void setSendNumberOnCreate(boolean sendNumberOnCreate) {
        this.sendNumberOnCreate = sendNumberOnCreate;
    }

    /**
     * Returns whether background polling and retry scheduled tasks are enabled.
     *
     * @return {@code true} if scheduler is enabled
     */
    public boolean isSchedulerEnabled() {
        return schedulerEnabled;
    }

    /**
     * Enables or disables background ServiceNow sync scheduling.
     *
     * @param schedulerEnabled scheduler enabled flag
     */
    public void setSchedulerEnabled(boolean schedulerEnabled) {
        this.schedulerEnabled = schedulerEnabled;
    }

    /**
     * Returns the fixed delay in milliseconds between background ServiceNow poll runs.
     *
     * @return poll interval in ms
     */
    public long getPollIntervalMs() {
        return pollIntervalMs;
    }

    /**
     * Sets the fixed delay in milliseconds between background ServiceNow poll runs.
     *
     * @param pollIntervalMs poll interval in ms
     */
    public void setPollIntervalMs(long pollIntervalMs) {
        this.pollIntervalMs = pollIntervalMs;
    }

    /**
     * Returns the fixed delay in milliseconds between failed-sync retry runs.
     *
     * @return retry interval in ms
     */
    public long getRetryIntervalMs() {
        return retryIntervalMs;
    }

    /**
     * Sets the fixed delay in milliseconds between failed-sync retry runs.
     *
     * @param retryIntervalMs retry interval in ms
     */
    public void setRetryIntervalMs(long retryIntervalMs) {
        this.retryIntervalMs = retryIntervalMs;
    }

    /**
     * Returns the maximum number of retry attempts allowed for a failed sync log entry.
     *
     * @return maximum retry attempts
     */
    public int getMaxRetries() {
        return maxRetries;
    }

    /**
     * Sets the maximum number of retry attempts allowed for a failed sync log entry.
     *
     * @param maxRetries maximum retry attempts
     */
    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    /**
     * Returns the shared secret expected in {@code X-ICC-Webhook-Secret} for webhook calls.
     *
     * @return configured webhook secret
     */
    public String getWebhookSecret() {
        return webhookSecret;
    }

    /**
     * Sets the shared secret expected in {@code X-ICC-Webhook-Secret} for webhook calls.
     *
     * @param webhookSecret webhook shared secret
     */
    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    /**
     * Checks whether instance URL, username, and password are all non-blank.
     *
     * @return {@code true} if ServiceNow credentials are configured
     */
    public boolean isCredentialsConfigured() {
        return instanceUrl != null && !instanceUrl.isBlank()
                && username != null && !username.isBlank()
                && password != null && !password.isBlank();
    }

    /**
     * Returns the trimmed ServiceNow instance URL with trailing slashes removed.
     *
     * @return normalized base URL, or an empty string if unset
     */
    public String normalizedBaseUrl() {
        if (instanceUrl == null) {
            return "";
        }
        String trimmed = instanceUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
