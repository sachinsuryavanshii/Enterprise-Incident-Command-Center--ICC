package com.icc.incident.dto;

import com.icc.incident.entity.CommentType;

import java.time.LocalDateTime;

/** Normalized incident comment or work note returned to API clients. */
public record CommentResponse(
        String id,
        String incidentNumber,
        CommentType type,
        String body,
        String authorSysId,
        String authorName,
        String source,
        String snCommentSysId,
        String syncStatus,
        LocalDateTime createdAt) {
}
