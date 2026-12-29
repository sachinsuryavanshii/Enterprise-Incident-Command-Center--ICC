package com.icc.incident.dto;

/** Service Catalog record producer metadata returned from ServiceNow. */
public record CatalogItemResponse(
        String id,
        String title,
        String summary,
        String category,
        String snTable,
        String itemType) {
}
