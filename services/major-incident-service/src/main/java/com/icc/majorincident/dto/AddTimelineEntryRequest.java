package com.icc.majorincident.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request payload for appending a war-room timeline entry to a Major Incident. */
public record AddTimelineEntryRequest(@NotBlank @Size(max = 4000) String text) {
}
