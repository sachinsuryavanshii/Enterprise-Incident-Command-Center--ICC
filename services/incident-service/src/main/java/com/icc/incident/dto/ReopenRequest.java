package com.icc.incident.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload containing the mandatory reason when reopening a resolved incident. */
public record ReopenRequest(
        @NotBlank(message = "Reopen reason is required")
        @Size(max = 2000) String reason) {
}
