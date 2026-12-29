package com.icc.incident.servicenow;

import com.icc.common.error.BadRequestException;
import com.icc.common.error.ConflictException;
import com.icc.common.error.ForbiddenException;
import com.icc.common.error.NotFoundException;
import com.icc.incident.dto.CatalogItemResponse;
import com.icc.incident.dto.IncidentMetadataResponse;
import com.icc.incident.dto.IncidentSubcategoriesResponse;
import com.icc.incident.servicenow.ServiceNowDtos.PagedRemoteIncidents;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowConnectionTestResponse;
import com.icc.incident.servicenow.ServiceNowDtos.ServiceNowRemoteIncident;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * MockRestServiceServer tests for {@link ServiceNowClient} covering connection diagnostics,
 * CRUD/query/SLA/journal HTTP flows, error translation, metadata caching, and static mappers.
 */
class ServiceNowClientMockServerTest {

    /** Verifies connection testing across disabled, mock, unconfigured, live 200, and server-error cases. */
    @Test
    void testConnectionCoversDisabledMockUnconfiguredSuccessAndFailure() {
        ServiceNowProperties props = new ServiceNowProperties();
        props.setEnabled(false);
        ServiceNowClient disabled = new ServiceNowClient(props, RestClient.builder());
        assertThat(disabled.testConnection().connected()).isFalse();

        props.setEnabled(true);
        props.setMockMode(true);
        ServiceNowClient mockClient = new ServiceNowClient(props, RestClient.builder());
        assertThat(mockClient.testConnection().connected()).isTrue();
        assertThat(mockClient.testConnection().mockMode()).isTrue();

        props.setMockMode(false);
        props.setInstanceUrl("https://sn.test.local/");
        props.setUsername("");
        ServiceNowClient missingCreds = new ServiceNowClient(props, RestClient.builder());
        assertThat(missingCreds.testConnection().connected()).isFalse();

        props = liveProps();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient.Builder spyBuilder = spy(builder);
        doReturn(spyBuilder).when(spyBuilder).requestFactory(any());
        ServiceNowClient live = new ServiceNowClient(props, spyBuilder);

        server.expect(requestTo(containsString("/api/now/table/incident?sysparm_limit=1")))
                .andExpect(header("Authorization", org.hamcrest.Matchers.startsWith("Basic ")))
                .andRespond(withSuccess("{\"result\":[{\"sys_id\":\"s1\"}]}", MediaType.APPLICATION_JSON));
        ServiceNowConnectionTestResponse ok = live.testConnection();
        assertThat(ok.connected()).isTrue();
        assertThat(ok.sampleCount()).isEqualTo(1);
        server.verify();

        server.reset();
        server.expect(requestTo(containsString("/api/now/table/incident?sysparm_limit=1")))
                .andRespond(withServerError());
        ServiceNowConnectionTestResponse down = live.testConnection();
        assertThat(down.connected()).isFalse();
        assertThat(down.message()).contains("Connection failed");
    }

    /** Verifies create, patch, fetch, query pagination headers, journal entries, and SLA fallback against mock HTTP responses. */
    @Test
    void createPatchFetchQuerySlasAndJournalsWorkAgainstMockedServiceNowHttpResponses() {
        ServiceNowProperties props = liveProps();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient.Builder spyBuilder = spy(builder);
        doReturn(spyBuilder).when(spyBuilder).requestFactory(any());
        ServiceNowClient client = new ServiceNowClient(props, spyBuilder);

        String sampleIncidentJson = """
                {"result":{
                  "sys_id":{"value":"sn-inc-1"},
                  "number":{"value":"INC0010500"},
                  "short_description":{"value":"Core switch down"},
                  "description":{"value":"Packet loss on core switch"},
                  "state":{"value":"2","display_value":"In Progress"},
                  "impact":{"value":"1"},
                  "urgency":{"value":"1"},
                  "priority":{"value":"1"},
                  "category":{"value":"network","display_value":"Network"},
                  "subcategory":{"value":"vpn","display_value":"VPN"},
                  "assignment_group":{"value":"g-net","display_value":"Network"},
                  "assigned_to":{"value":"u-sai","display_value":"Sai Vivek"},
                  "caller_id":{"value":"u-priya","display_value":"Priya Nair"},
                  "sys_created_on":{"value":"2026-12-01 10:00:00"},
                  "sys_updated_on":{"value":"2026-12-01 10:05:00"}
                }}
                """;

        server.expect(method(HttpMethod.POST))
                .andExpect(requestTo(containsString("/api/now/table/incident?")))
                .andRespond(withSuccess(sampleIncidentJson, MediaType.APPLICATION_JSON));

        ServiceNowRemoteIncident created = client.createIncident(Map.of("short_description", "Core switch down"));
        assertThat(created.number()).isEqualTo("INC0010500");
        assertThat(created.priority()).isEqualTo("1");
        assertThat(created.categoryValue()).isEqualTo("network");
        assertThat(created.assignmentGroupName()).isEqualTo("Network");

        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andExpect(requestTo(containsString("/api/now/table/incident/sn-inc-1")))
                .andRespond(withSuccess(sampleIncidentJson, MediaType.APPLICATION_JSON));
        ServiceNowRemoteIncident patched = client.patchIncident("sn-inc-1", Map.of("state", "2"));
        assertThat(patched.sysId()).isEqualTo("sn-inc-1");

        // Fetch by sys_id 404 -> NotFoundException
        server.reset();
        server.expect(requestTo(containsString("/api/now/table/incident/missing-id")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> client.fetchIncident("missing-id"))
                .isInstanceOf(NotFoundException.class);

        // Fetch by INC number + X-Total-Count header
        server.reset();
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Total-Count", "42");
        server.expect(requestTo(containsString("number%3DINC0010500")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"sn-inc-1"},"number":{"value":"INC0010500"},"state":{"value":"1"}}]}
                        """, MediaType.APPLICATION_JSON).headers(headers));
        PagedRemoteIncidents paged = client.queryIncidents("number=INC0010500", 0, 10);
        assertThat(paged.totalCount()).isEqualTo(42L);
        assertThat(paged.items()).hasSize(1);

        // Journals and SLAs
        server.reset();
        server.expect(requestTo(containsString("/api/now/table/sys_journal_field")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":"j1","element_id":"sn-inc-1","element":"work_notes","value":"Investigating","sys_created_by":"sai.vivek@icc.com","sys_created_on":"2026-12-01 10:02:00"}]}
                        """, MediaType.APPLICATION_JSON));
        assertThat(client.fetchIncidentJournalEntries("sn-inc-1")).hasSize(1);

        server.reset();
        server.expect(requestTo(containsString("/api/now/table/task_sla")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"sla1"},"sla":{"display_value":"Priority 1 Resolution"},"stage":{"display_value":"In progress"},"percentage":{"display_value":"25"},"planned_end_time":{"display_value":"2026-12-01 14:00:00"},"has_breached":{"value":"false"}}]}
                        """, MediaType.APPLICATION_JSON));
        assertThat(client.fetchIncidentSlas("sn-inc-1")).hasSize(1);

        // SLA error returns empty list gracefully
        server.reset();
        server.expect(requestTo(containsString("/api/now/table/task_sla")))
                .andRespond(withServerError());
        assertThat(client.fetchIncidentSlas("sn-inc-1")).isEmpty();
    }

    /** Verifies ServiceNow 4xx error translation, choice/metadata caching, and catalog producer category inference. */
    @Test
    void translatesServiceNowBusinessRuleErrorsAndCachesMetadataSubcategoriesCatalog() {
        ServiceNowProperties props = liveProps();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient.Builder spyBuilder = spy(builder);
        doReturn(spyBuilder).when(spyBuilder).requestFactory(any());
        ServiceNowClient client = new ServiceNowClient(props, spyBuilder);

        // Error translations: proposer -> Forbidden, closed -> Conflict, other 400 -> BadRequest
        server.expect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"detail\":\"Proposer cannot approve their own proposal\"}}"));
        assertThatThrownBy(() -> client.patchIncident("s1", Map.of("u_major_incident_state", "DECLARED")))
                .isInstanceOf(ForbiddenException.class);

        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"message\":\"Closed incidents cannot be reopened\"}}"));
        assertThatThrownBy(() -> client.patchIncident("s1", Map.of("state", "2")))
                .isInstanceOf(ConflictException.class);

        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).body("raw invalid body"));
        assertThatThrownBy(() -> client.patchIncident("s1", Map.of("short_description", "")))
                .isInstanceOf(BadRequestException.class);

        // Metadata + Subcategories + Catalog Items + Caching
        server.reset();
        server.expect(requestTo(containsString("element%3Dcategory")))
                .andRespond(withSuccess("{\"result\":[{\"value\":\"network\",\"label\":\"Network\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("element%3Dstate")))
                .andRespond(withSuccess("{\"result\":[{\"value\":\"1\",\"label\":\"New\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("element%3Dclose_code")))
                .andRespond(withSuccess("{\"result\":[{\"value\":\"Resolved Permanent\",\"label\":\"Resolved Permanent\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_dictionary")))
                .andRespond(withSuccess("{\"result\":[{\"element\":\"subcategory\",\"mandatory\":\"true\"}]}", MediaType.APPLICATION_JSON));
        IncidentMetadataResponse meta1 = client.fetchIncidentMetadata();
        IncidentMetadataResponse meta2 = client.fetchIncidentMetadata();
        assertThat(meta1.subcategoryRequired()).isTrue();
        assertThat(meta2).isSameAs(meta1);
        server.verify();

        server.reset();
        server.expect(requestTo(containsString("element%3Dsubcategory")))
                .andRespond(withSuccess("{\"result\":[{\"value\":\"vpn\",\"label\":\"VPN\"}]}", MediaType.APPLICATION_JSON));
        IncidentSubcategoriesResponse subs = client.fetchSubcategories("Network");
        assertThat(subs.category()).isEqualTo("network");
        assertThat(subs.subcategories()).hasSize(1);
        // Second call uses cache
        assertThat(client.fetchSubcategories("Network").subcategories()).hasSize(1);
        assertThat(client.resolveCloseCode("permanent")).isEqualTo("Resolved Permanent");
        server.verify();

        server.reset();
        server.expect(requestTo(containsString("/api/now/table/sc_cat_item_producer")))
                .andRespond(withSuccess("""
                        {"result":[
                          {"sys_id":{"value":"c1"},"name":{"display_value":"Password Reset"},"short_description":{"display_value":"Reset account"},"table_name":{"value":"incident"}},
                          {"sys_id":{"value":"c2"},"name":{"display_value":"Database Backup Failure"},"short_description":{"display_value":"DB issue"},"table_name":{"value":"incident"}},
                          {"sys_id":{"value":"c3"},"name":{"display_value":"Network VPN Issue"},"short_description":{"display_value":"VPN"},"table_name":{"value":"incident"}},
                          {"sys_id":{"value":"c4"},"name":{"display_value":"Application Outage"},"short_description":{"display_value":"App down"},"table_name":{"value":"incident"}}
                        ]}
                        """, MediaType.APPLICATION_JSON));
        List<CatalogItemResponse> items = client.listCatalogItems();
        assertThat(items).extracting(CatalogItemResponse::category)
                .containsExactly("access", "database", "network", "software");
    }

    /** Verifies static state normalization, description, and category mapping helpers handle all variants. */
    @Test
    void stateAndCategoryStaticMappersHandleAllVariants() {
        assertThat(ServiceNowClient.toNormalizedStateName(null)).isEqualTo("NEW");
        assertThat(ServiceNowClient.toNormalizedStateName("6")).isEqualTo("RESOLVED");
        assertThat(ServiceNowClient.toNormalizedStateName("8")).isEqualTo("CANCELLED");
        assertThat(ServiceNowClient.describeServiceNowState("3")).isEqualTo("On Hold");
        assertThat(ServiceNowClient.describeServiceNowState("99")).isEqualTo("99");
        assertThat(ServiceNowClient.toServiceNowCategory(null)).isEqualTo("inquiry");
        assertThat(ServiceNowClient.toServiceNowCategory("Other")).isEqualTo("inquiry");
        assertThat(ServiceNowClient.toServiceNowCategory("Database")).isEqualTo("database");
    }

    /** Builds configured live-mode {@link ServiceNowProperties} for MockRestServiceServer tests. */
    private static ServiceNowProperties liveProps() {
        ServiceNowProperties props = new ServiceNowProperties();
        props.setEnabled(true);
        props.setMockMode(false);
        props.setInstanceUrl("https://sn.test.local/");
        props.setUsername("sn_api");
        props.setPassword("sn_pass");
        return props;
    }
}
