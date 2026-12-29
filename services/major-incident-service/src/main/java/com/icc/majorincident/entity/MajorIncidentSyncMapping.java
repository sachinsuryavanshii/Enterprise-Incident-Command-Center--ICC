package com.icc.majorincident.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** JPA entity tracking synchronization state between ServiceNow major incidents and ICC. */
@Entity
@Table(name = "major_incident_sync_mapping")
public class MajorIncidentSyncMapping {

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

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    /** Default constructor required by JPA. */
    protected MajorIncidentSyncMapping() {
    }

    /** Creates a synced mapping record for a ServiceNow incident. */
    public MajorIncidentSyncMapping(String incidentNumber, String snSysId, String syncSource, String snUpdatedOn) {
        this.incidentNumber = incidentNumber;
        this.snSysId = snSysId;
        this.syncStatus = "SYNCED";
        this.syncSource = syncSource;
        this.lastSyncedAt = LocalDateTime.now();
        this.snUpdatedOn = snUpdatedOn;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    /** Returns the mapped ServiceNow incident number. */
    public String getIncidentNumber() {
        return incidentNumber;
    }

    /** Updates the mapped ServiceNow incident number. */
    public void setIncidentNumber(String incidentNumber) {
        this.incidentNumber = incidentNumber;
    }

    /** Returns the ServiceNow record sys_id. */
    public String getSnSysId() {
        return snSysId;
    }

    /** Returns the current synchronization status label. */
    public String getSyncStatus() {
        return syncStatus;
    }

    /** Sets the current synchronization status label. */
    public void setSyncStatus(String syncStatus) {
        this.syncStatus = syncStatus;
    }

    /** Returns the origin of the latest sync update (for example, icc or servicenow). */
    public String getSyncSource() {
        return syncSource;
    }

    /** Sets the origin of the latest sync update. */
    public void setSyncSource(String syncSource) {
        this.syncSource = syncSource;
    }

    /** Returns the timestamp of the last successful sync. */
    public LocalDateTime getLastSyncedAt() {
        return lastSyncedAt;
    }

    /** Sets the timestamp of the last successful sync. */
    public void setLastSyncedAt(LocalDateTime lastSyncedAt) {
        this.lastSyncedAt = lastSyncedAt;
    }

    /** Returns the ServiceNow sys_updated_on string recorded during the last sync. */
    public String getSnUpdatedOn() {
        return snUpdatedOn;
    }

    /** Sets the ServiceNow sys_updated_on string recorded during sync. */
    public void setSnUpdatedOn(String snUpdatedOn) {
        this.snUpdatedOn = snUpdatedOn;
    }

    /** Updates the local record modification timestamp. */
    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
