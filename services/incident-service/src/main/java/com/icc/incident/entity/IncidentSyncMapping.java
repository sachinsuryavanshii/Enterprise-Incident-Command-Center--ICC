package com.icc.incident.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Guideline 5 MySQL-only metadata: maps canonical INC number {@code <->} ServiceNow sys_id
 * and tracks two-way synchronization state, timestamps, and error counts.
 */
@Entity
@Table(name = "incident_sync_mapping")
public class IncidentSyncMapping {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String incidentNumber;

    @Column(nullable = false, unique = true, length = 64)
    private String snSysId;

    @Column(nullable = false, length = 20)
    private String syncStatus = "SYNCED";

    @Column(nullable = false, length = 20)
    private String syncSource = "icc";

    private LocalDateTime lastSyncedAt;

    @Column(length = 32)
    private String snUpdatedOn;

    @Column(length = 500)
    private String syncError;

    private int syncRetryCount;

    @Column(length = 64)
    private String correlationId;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    /** Default constructor required by JPA. */
    protected IncidentSyncMapping() {
    }

    /**
     * Creates a new mapping between an ICC incident number and a ServiceNow {@code sys_id}.
     *
     * @param incidentNumber canonical ServiceNow incident number
     * @param snSysId ServiceNow record {@code sys_id}
     * @param syncStatus initial synchronization status
     * @param syncSource origin of the synchronization ({@code icc} or {@code servicenow})
     * @param lastSyncedAt timestamp of the sync
     * @param snUpdatedOn ServiceNow {@code sys_updated_on} timestamp string
     * @param correlationId distributed tracing correlation identifier
     */
    public IncidentSyncMapping(String incidentNumber, String snSysId, String syncStatus,
                               String syncSource, LocalDateTime lastSyncedAt, String snUpdatedOn,
                               String correlationId) {
        this.incidentNumber = incidentNumber;
        this.snSysId = snSysId;
        this.syncStatus = syncStatus;
        this.syncSource = syncSource;
        this.lastSyncedAt = lastSyncedAt;
        this.snUpdatedOn = snUpdatedOn;
        this.correlationId = correlationId;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    /**
     * Returns the database primary key.
     *
     * @return mapping entity ID
     */
    public Long getId() {
        return id;
    }

    /**
     * Returns the canonical ServiceNow incident number.
     *
     * @return incident number (e.g., {@code INC0010001})
     */
    public String getIncidentNumber() {
        return incidentNumber;
    }

    /**
     * Sets the canonical ServiceNow incident number.
     *
     * @param incidentNumber incident number to associate
     */
    public void setIncidentNumber(String incidentNumber) {
        this.incidentNumber = incidentNumber;
    }

    /**
     * Returns the ServiceNow {@code sys_id} for the mapped incident.
     *
     * @return ServiceNow {@code sys_id}
     */
    public String getSnSysId() {
        return snSysId;
    }

    /**
     * Sets the ServiceNow {@code sys_id} for the mapped incident.
     *
     * @param snSysId ServiceNow {@code sys_id}
     */
    public void setSnSysId(String snSysId) {
        this.snSysId = snSysId;
    }

    /**
     * Returns the current synchronization status ({@code SYNCED} or {@code SYNC_FAILED}).
     *
     * @return sync status string
     */
    public String getSyncStatus() {
        return syncStatus;
    }

    /**
     * Sets the synchronization status.
     *
     * @param syncStatus sync status string
     */
    public void setSyncStatus(String syncStatus) {
        this.syncStatus = syncStatus;
    }

    /**
     * Returns the origin source of the last recorded sync ({@code icc} or {@code servicenow}).
     *
     * @return sync source identifier
     */
    public String getSyncSource() {
        return syncSource;
    }

    /**
     * Sets the origin source of the last recorded sync.
     *
     * @param syncSource sync source identifier
     */
    public void setSyncSource(String syncSource) {
        this.syncSource = syncSource;
    }

    /**
     * Returns the timestamp of the most recent synchronization.
     *
     * @return last sync timestamp
     */
    public LocalDateTime getLastSyncedAt() {
        return lastSyncedAt;
    }

    /**
     * Sets the timestamp of the most recent synchronization.
     *
     * @param lastSyncedAt last sync timestamp
     */
    public void setLastSyncedAt(LocalDateTime lastSyncedAt) {
        this.lastSyncedAt = lastSyncedAt;
    }

    /**
     * Returns the ServiceNow {@code sys_updated_on} value observed at last sync.
     *
     * @return ServiceNow UTC timestamp string
     */
    public String getSnUpdatedOn() {
        return snUpdatedOn;
    }

    /**
     * Sets the ServiceNow {@code sys_updated_on} value observed at last sync.
     *
     * @param snUpdatedOn ServiceNow UTC timestamp string
     */
    public void setSnUpdatedOn(String snUpdatedOn) {
        this.snUpdatedOn = snUpdatedOn;
    }

    /**
     * Returns the truncated error message from the last failed sync, if any.
     *
     * @return sync error message or {@code null}
     */
    public String getSyncError() {
        return syncError;
    }

    /**
     * Sets the error message for a failed sync attempt.
     *
     * @param syncError error detail or {@code null} when cleared
     */
    public void setSyncError(String syncError) {
        this.syncError = syncError;
    }

    /**
     * Returns the number of consecutive failed sync attempts.
     *
     * @return sync retry count
     */
    public int getSyncRetryCount() {
        return syncRetryCount;
    }

    /**
     * Sets the consecutive failed sync attempt count.
     *
     * @param syncRetryCount retry count
     */
    public void setSyncRetryCount(int syncRetryCount) {
        this.syncRetryCount = syncRetryCount;
    }

    /**
     * Returns the correlation ID captured during the last sync.
     *
     * @return correlation ID or {@code null}
     */
    public String getCorrelationId() {
        return correlationId;
    }

    /**
     * Sets the correlation ID for the last sync operation.
     *
     * @param correlationId correlation ID
     */
    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    /**
     * Returns the creation timestamp of this mapping record.
     *
     * @return creation timestamp
     */
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    /**
     * Returns the last update timestamp of this mapping record.
     *
     * @return last update timestamp
     */
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Sets the last update timestamp of this mapping record.
     *
     * @param updatedAt update timestamp
     */
    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
