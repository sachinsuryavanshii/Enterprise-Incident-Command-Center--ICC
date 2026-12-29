package com.icc.rca.dto;

import java.time.LocalDateTime;

/** API representation of a Problem journal comment or work note entry. */
public record ProblemCommentResponse(
        String id,
        String type,
        String body,
        String authorName,
        String source,
        LocalDateTime createdAt) {
}
