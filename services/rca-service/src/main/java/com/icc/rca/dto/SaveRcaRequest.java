package com.icc.rca.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload for saving root cause analysis, category, and workaround notes. */
public record SaveRcaRequest(
        @NotBlank @Size(max = 4000) String rootCause,
        @NotBlank @Size(max = 120) String rootCauseCategory,
        @Size(max = 4000) String workaround) {
}
