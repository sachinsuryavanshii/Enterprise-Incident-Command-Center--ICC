package com.icc.majorincident.dto;

import jakarta.validation.constraints.NotBlank;

/** Request payload specifying the target status for a Major Incident lifecycle transition. */
public record ChangeStatusRequest(@NotBlank String status) {
}
