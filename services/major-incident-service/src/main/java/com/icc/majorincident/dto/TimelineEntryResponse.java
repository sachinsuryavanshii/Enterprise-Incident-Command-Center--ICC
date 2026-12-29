package com.icc.majorincident.dto;

import java.time.LocalDateTime;

/** API representation of a single Major Incident war-room timeline entry. */
public record TimelineEntryResponse(
        String id,
        String entryType,
        String text,
        String authorName,
        String source,
        LocalDateTime createdAt) {
}
