package com.icc.incident.dto;

import java.util.List;

/** ServiceNow incident choice lists and subcategory requirement metadata. */
public record IncidentMetadataResponse(
        List<ChoiceOption> categories,
        List<ChoiceOption> states,
        List<ChoiceOption> closeCodes,
        boolean subcategoryRequired) {

    /** Value/label option pair representing a ServiceNow choice entry. */
    public record ChoiceOption(String value, String label) {
    }
}
