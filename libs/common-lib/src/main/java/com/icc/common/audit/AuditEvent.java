package com.icc.common.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Application-specific audit trail stored in MySQL. Uses ServiceNow sys_ids/numbers as references.
 */
@Entity
@Table(name = "audit_event")
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String actorSysId;
    private String action;
    private String entityType;
    private String entityRef;
    private String details;
    private String correlationId;

    @Column(insertable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Creates an empty audit event instance for JPA hydration.
     */
    protected AuditEvent() {
    }

    /**
     * Creates a new audit event capturing actor, action, target entity, details, and correlation ID.
     */
    public AuditEvent(String actorSysId, String action, String entityType, String entityRef,
                      String details, String correlationId) {
        this.actorSysId = actorSysId;
        this.action = action;
        this.entityType = entityType;
        this.entityRef = entityRef;
        this.details = details;
        this.correlationId = correlationId;
    }

    /**
     * Returns the database identifier of this audit event.
     */
    public Long getId() {
        return id;
    }

    /**
     * Returns the ServiceNow sys_id of the actor who performed the action.
     */
    public String getActorSysId() {
        return actorSysId;
    }

    /**
     * Returns the recorded action name.
     */
    public String getAction() {
        return action;
    }

    /**
     * Returns the type of entity affected by the action.
     */
    public String getEntityType() {
        return entityType;
    }

    /**
     * Returns the reference identifier of the affected entity.
     */
    public String getEntityRef() {
        return entityRef;
    }

    /**
     * Returns contextual details recorded with the event.
     */
    public String getDetails() {
        return details;
    }

    /**
     * Returns the request correlation ID active when the event was recorded.
     */
    public String getCorrelationId() {
        return correlationId;
    }

    /**
     * Returns the database-generated creation timestamp of this audit event.
     */
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
