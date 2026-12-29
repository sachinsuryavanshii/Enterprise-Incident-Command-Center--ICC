package com.icc.incident.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Dead-letter / retry log entity recording failed outbound ServiceNow synchronization operations.
 */
@Entity
@Table(name = "sync_error_log")
public class SyncErrorLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 30)
    private String entityType;

    @Column(length = 40)
    private String incidentNumber;

    @Column(length = 64)
    private String snSysId;

    @Column(nullable = false, length = 30)
    private String operation;

    @Column(columnDefinition = "TEXT")
    private String payloadJson;

    @Column(nullable = false, length = 1000)
    private String errorMessage;

    private int retryCount;
    private boolean resolved;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime lastAttemptAt = LocalDateTime.now();

    /** Default constructor required by JPA. */
    protected SyncErrorLog() {
    }

    /**
     * Creates a new unresolved sync error log entry for a failed ServiceNow operation.
     *
     * @param entityType logical entity type (e.g., {@code INCIDENT})
     * @param incidentNumber incident number associated with the failure
     * @param snSysId ServiceNow {@code sys_id} if already known
     * @param operation failed operation name (e.g., {@code CREATE}, {@code UPDATE})
     * @param payloadJson serialized JSON request payload for replay
     * @param errorMessage error detail recorded from the failure
     */
    public SyncErrorLog(String entityType, String incidentNumber, String snSysId,
                        String operation, String payloadJson, String errorMessage) {
        this.entityType = entityType;
        this.incidentNumber = incidentNumber;
        this.snSysId = snSysId;
        this.operation = operation;
        this.payloadJson = payloadJson;
        this.errorMessage = errorMessage;
        this.retryCount = 0;
        this.resolved = false;
        this.createdAt = LocalDateTime.now();
        this.lastAttemptAt = LocalDateTime.now();
    }

    /**
     * Returns the database primary key.
     *
     * @return error log ID
     */
    public Long getId() {
        return id;
    }

    /**
     * Returns the logical entity type for this failed sync entry.
     *
     * @return entity type
     */
    public String getEntityType() {
        return entityType;
    }

    /**
     * Returns the incident number associated with this failure, if present.
     *
     * @return incident number or {@code null}
     */
    public String getIncidentNumber() {
        return incidentNumber;
    }

    /**
     * Returns the ServiceNow {@code sys_id} associated with this failure, if present.
     *
     * @return ServiceNow {@code sys_id} or {@code null}
     */
    public String getSnSysId() {
        return snSysId;
    }

    /**
     * Returns the failed operation name.
     *
     * @return operation identifier
     */
    public String getOperation() {
        return operation;
    }

    /**
     * Returns the serialized JSON payload stored for retry playback.
     *
     * @return JSON payload string or {@code null}
     */
    public String getPayloadJson() {
        return payloadJson;
    }

    /**
     * Returns the latest recorded error message.
     *
     * @return error message
     */
    public String getErrorMessage() {
        return errorMessage;
    }

    /**
     * Returns the number of retry attempts performed so far.
     *
     * @return retry count
     */
    public int getRetryCount() {
        return retryCount;
    }

    /**
     * Indicates whether this sync failure has been resolved or discarded.
     *
     * @return {@code true} if resolved
     */
    public boolean isResolved() {
        return resolved;
    }

    /**
     * Increments the retry counter, updates {@code lastAttemptAt}, and records the truncated error message.
     *
     * @param message failure message from the retry attempt
     */
    public void markAttemptFailed(String message) {
        this.retryCount += 1;
        this.lastAttemptAt = LocalDateTime.now();
        this.errorMessage = message == null ? "Sync retry failed"
                : (message.length() > 950 ? message.substring(0, 950) : message);
    }

    /**
     * Marks this sync error log entry as resolved and updates {@code lastAttemptAt}.
     */
    public void markResolved() {
        this.resolved = true;
        this.lastAttemptAt = LocalDateTime.now();
    }
}
