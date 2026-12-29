package com.icc.incident.dto;

import com.icc.incident.dto.IncidentMetadataResponse.ChoiceOption;

import java.util.List;

/** Subcategory options and mandatory status for a given ServiceNow incident category. */
public record IncidentSubcategoriesResponse(
        String category,
        boolean required,
        List<ChoiceOption> subcategories) {
}
