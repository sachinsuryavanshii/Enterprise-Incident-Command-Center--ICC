package com.icc.rca.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Request payload for creating a Problem record and linking it to incidents. */
public record CreateProblemRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(max = 4000) String description,
        @NotEmpty List<@NotBlank String> incidentIds,
        String majorIncidentId) {
}
