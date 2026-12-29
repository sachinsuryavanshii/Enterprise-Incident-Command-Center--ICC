package com.icc.rca.dto;

import java.time.LocalDate;

/** API representation of a corrective action task linked to a Problem. */
public record ActionResponse(
        String id,
        String number,
        String problemSysId,
        String description,
        String ownerSysId,
        String ownerName,
        LocalDate dueDate,
        String stateCode,
        String status) {
}
