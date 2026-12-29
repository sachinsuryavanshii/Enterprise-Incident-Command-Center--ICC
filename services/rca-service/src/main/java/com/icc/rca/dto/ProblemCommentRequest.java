package com.icc.rca.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload for posting a comment or work note on a Problem. */
public record ProblemCommentRequest(
        @NotBlank(message = "Comment text is required")
        @Size(max = 2000, message = "Comment must be at most 2000 characters")
        String body,
        String type) {
}
