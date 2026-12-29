package com.icc.incident.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Persists incremental polling cursor watermarks for ServiceNow synchronization.
 */
@Entity
@Table(name = "sync_cursor")
public class SyncCursor {

    @Id
    private String cursorKey;

    private String cursorValue;
    private LocalDateTime updatedAt;

    /** Default constructor required by JPA. */
    protected SyncCursor() {
    }

    /**
     * Creates a sync cursor initialized with a key and starting watermark value.
     *
     * @param cursorKey unique cursor identifier
     * @param cursorValue initial watermark string
     */
    public SyncCursor(String cursorKey, String cursorValue) {
        this.cursorKey = cursorKey;
        this.cursorValue = cursorValue;
        this.updatedAt = LocalDateTime.now();
    }

    /**
     * Returns the unique key identifying this cursor.
     *
     * @return cursor key
     */
    public String getCursorKey() {
        return cursorKey;
    }

    /**
     * Returns the current persisted cursor watermark value.
     *
     * @return cursor value
     */
    public String getCursorValue() {
        return cursorValue;
    }

    /**
     * Advances the cursor value and refreshes {@code updatedAt} to the current time.
     *
     * @param cursorValue new watermark value
     */
    public void updateValue(String cursorValue) {
        this.cursorValue = cursorValue;
        this.updatedAt = LocalDateTime.now();
    }

    /**
     * Returns the timestamp when the cursor was last updated.
     *
     * @return last update timestamp
     */
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
