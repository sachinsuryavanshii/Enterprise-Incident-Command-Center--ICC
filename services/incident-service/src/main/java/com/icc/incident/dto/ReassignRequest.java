package com.icc.incident.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;

/** Request payload specifying the target ServiceNow assignment group {@code sys_id}. */
public record ReassignRequest(
        @NotBlank @JsonAlias({"teamId", "snGroupSysId"}) String groupSysId) {
}
