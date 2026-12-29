package com.icc.rca.dto;

import jakarta.validation.constraints.NotBlank;

/** Request payload specifying the target state for a corrective action task transition. */
public record UpdateActionRequest(@NotBlank String status) {
}
