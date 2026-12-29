package com.icc.rca.servicenow;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for connecting to the ServiceNow Problem and RCA APIs. */
@ConfigurationProperties(prefix = "servicenow")
public class ServiceNowProblemProperties {

    private boolean enabled = true;
    private boolean mockMode = false;
    private String instanceUrl = "https://dev488052.service-now.com";
    private String username = "admin";
    private String password = "";
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 15000;
    private String problemWorkflowBaseUri = "/api/2320356/icc_problem";

    /** Returns whether ServiceNow integration is enabled. */
    public boolean isEnabled() {
        return enabled;
    }

    /** Sets whether ServiceNow integration is enabled. */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /** Returns whether synthetic mock responses are returned instead of HTTP calls. */
    public boolean isMockMode() {
        return mockMode;
    }

    /** Sets whether synthetic mock responses are returned instead of HTTP calls. */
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

    /** Returns the ServiceNow API username. */
    public String getUsername() {
        return username;
    }

    /** Sets the ServiceNow API username. */
    public void setUsername(String username) {
        this.username = username;
    }

    /** Returns the ServiceNow API password. */
    public String getPassword() {
        return password;
    }

    /** Sets the ServiceNow API password. */
    public void setPassword(String password) {
        this.password = password;
    }

    /** Returns the HTTP connection timeout in milliseconds. */
    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    /** Sets the HTTP connection timeout in milliseconds. */
    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    /** Returns the HTTP read timeout in milliseconds. */
    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    /** Sets the HTTP read timeout in milliseconds. */
    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    /** Returns the scripted REST base path for Problem and task workflow transitions. */
    public String getProblemWorkflowBaseUri() {
        return problemWorkflowBaseUri;
    }

    /** Sets the scripted REST base path for Problem and task workflow transitions. */
    public void setProblemWorkflowBaseUri(String problemWorkflowBaseUri) {
        this.problemWorkflowBaseUri = problemWorkflowBaseUri;
    }

    /** Returns the trimmed ServiceNow base URL without any trailing slash. */
    public String normalizedBaseUrl() {
        if (instanceUrl == null) {
            return "";
        }
        String trimmed = instanceUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
