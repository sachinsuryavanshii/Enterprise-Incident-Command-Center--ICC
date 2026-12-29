package com.icc.incident.controller;

import com.icc.common.error.NotFoundException;
import com.icc.common.jwt.JwtClaims;
import com.icc.incident.dto.CatalogItemResponse;
import com.icc.incident.dto.CatalogRequest;
import com.icc.incident.dto.CreateIncidentRequest;
import com.icc.incident.dto.IncidentResponse;
import com.icc.incident.service.IncidentService;
import com.icc.incident.servicenow.ServiceNowClient;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Service Catalog sourced live from ServiceNow sc_cat_item_producer; fulfillment routing/SLA handled in SN. */
@RestController
@RequestMapping("/api/catalog")
@PreAuthorize("hasAnyRole('catalog', 'itil')")
public class CatalogController {

    private final ServiceNowClient serviceNowClient;
    private final IncidentService incidentService;

    /**
     * Creates a catalog controller backed by ServiceNow catalog lookup and incident creation.
     *
     * @param serviceNowClient client used to fetch catalog record producers
     * @param incidentService service used to create incidents from submitted catalog requests
     */
    public CatalogController(ServiceNowClient serviceNowClient, IncidentService incidentService) {
        this.serviceNowClient = serviceNowClient;
        this.incidentService = incidentService;
    }

    /**
     * Lists active Service Catalog record producers available for incident creation.
     *
     * @return list of catalog items
     */
    @GetMapping("/items")
    public List<CatalogItemResponse> listItems() {
        return serviceNowClient.listCatalogItems();
    }

    /**
     * Submits a request against the specified Service Catalog item and creates a corresponding incident.
     *
     * @param itemId ServiceNow catalog item {@code sys_id}
     * @param request catalog submission payload
     * @param caller authenticated caller claims
     * @return created incident response
     * @throws NotFoundException if no catalog item matches {@code itemId}
     */
    @PostMapping("/items/{itemId}/request")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentResponse submitRequest(@PathVariable String itemId,
                                          @Valid @RequestBody CatalogRequest request,
                                          @AuthenticationPrincipal JwtClaims caller) {
        CatalogItemResponse item = serviceNowClient.listCatalogItems().stream()
                .filter(i -> i.id().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Catalog item", itemId));

        String category = (request.category() != null && !request.category().isBlank())
                ? request.category()
                : item.category();
        int impact = request.impact() != null ? request.impact() : 2;
        int urgency = request.urgency() != null ? request.urgency() : 2;

        return incidentService.create(
                new CreateIncidentRequest(request.shortDescription(), request.details(), category,
                        request.subcategory(), impact, urgency),
                caller);
    }
}
