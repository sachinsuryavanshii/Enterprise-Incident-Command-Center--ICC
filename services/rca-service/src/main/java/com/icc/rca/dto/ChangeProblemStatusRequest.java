package com.icc.rca.dto;

import jakarta.validation.constraints.NotBlank;

/** Request payload specifying the target state for a Problem workflow transition. */
public record ChangeProblemStatusRequest(@NotBlank String status) {
}
