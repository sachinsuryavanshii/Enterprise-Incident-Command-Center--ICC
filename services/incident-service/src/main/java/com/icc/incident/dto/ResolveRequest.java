package com.icc.incident.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload supplying the resolution close code and notes to resolve an incident. */
public record ResolveRequest(@NotBlank @Size(max = 60) String resolutionCode,
                             @NotBlank @Size(max = 4000) String resolutionNotes) {
}
