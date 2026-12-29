package com.icc.majorincident.servicenow;

import com.icc.common.error.BadRequestException;
import com.icc.common.error.ConflictException;
import com.icc.common.error.NotFoundException;
import com.icc.majorincident.servicenow.ServiceNowMajorIncidentClient.PagedMajorIncidents;
import com.icc.majorincident.servicenow.ServiceNowMajorIncidentClient.SnMajorIncident;
import com.icc.majorincident.servicenow.ServiceNowMajorIncidentClient.SnTimelineEntry;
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
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Unit and MockRestServiceServer tests for {@link ServiceNowMajorIncidentClient}. */
class ServiceNowMajorIncidentClientTest {

    /** Verifies synthetic responses and no-op behavior when mock mode is enabled. */
    @Test
    void mockModeHandlesFetchQueryPatchAndTimeline() {
        ServiceNowMajorIncidentProperties props = new ServiceNowMajorIncidentProperties();
        props.setMockMode(true);
        ServiceNowMajorIncidentClient client = new ServiceNowMajorIncidentClient(props, RestClient.builder());

        assertThat(client.fetch("sn-1").majorIncidentNumber()).isEqualTo("MI-0001");
        assertThat(client.query("", 0, 10).items()).isEmpty();
        assertThat(client.patch("sn-1", Map.of("u_major_incident_state", "MITIGATING")).miStatus()).isEqualTo("DECLARED");
        assertThat(client.fetchTimeline("sn-1")).isEmpty();
    }

    /** Verifies live HTTP fetch, query, patch, timeline parsing, and 4xx error translation. */
    @Test
    void liveModeFetchesBySysIdOrNumberQueriesTimelineAndTranslatesWorkflowErrors() {
        ServiceNowMajorIncidentProperties props = new ServiceNowMajorIncidentProperties();
        props.setEnabled(true);
        props.setMockMode(false);
        props.setInstanceUrl("https://sn.test.local/");
        props.setUsername("sn_api");
        props.setPassword("sn_pass");
        assertThat(props.normalizedBaseUrl()).isEqualTo("https://sn.test.local");

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient.Builder spyBuilder = spy(builder);
        doReturn(spyBuilder).when(spyBuilder).requestFactory(any());
        ServiceNowMajorIncidentClient client = new ServiceNowMajorIncidentClient(props, spyBuilder);

        String miJson = """
                {"result":{
                  "sys_id":{"value":"sn-mi-1"},
                  "number":{"value":"INC0010"},
                  "u_major_incident_number":{"value":"MI-0001"},
                  "short_description":{"value":"Outage"},
                  "u_major_impact_summary":{"value":"Global"},
                  "priority":{"value":"1"},
                  "state":{"value":"2","display_value":"In Progress"},
                  "u_major_commander":{"value":"u-mohit","display_value":"Mohit"},
                  "u_major_incident_state":{"value":"DECLARED"},
                  "u_major_declared_by":{"value":"u-mohit","display_value":"Mohit"},
                  "u_major_declared_at":{"value":"2026-12-01 09:00:00"},
                  "sys_updated_on":{"value":"2026-12-01 09:05:00"}
                }}
                """;

        // Fetch by sys_id 200 & 404
        server.expect(requestTo(containsString("/api/now/table/incident/sn-mi-1")))
                .andRespond(withSuccess(miJson, MediaType.APPLICATION_JSON));
        SnMajorIncident fetched = client.fetch("sn-mi-1");
        assertThat(fetched.majorIncidentNumber()).isEqualTo("MI-0001");

        server.reset();
        server.expect(requestTo(containsString("/api/now/table/incident/missing")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> client.fetch("missing"))
                .isInstanceOf(NotFoundException.class);

        // Fetch by MI- number & query header
        server.reset();
        HttpHeaders hdr = new HttpHeaders();
        hdr.add("X-Total-Count", "5");
        server.expect(requestTo(containsString("u_major_incident_number%3DMI-0001")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"sn-mi-1"},"number":{"value":"INC0010"},"u_major_incident_number":{"value":"MI-0001"},"u_major_incident_state":{"value":"DECLARED"}}]}
                        """, MediaType.APPLICATION_JSON).headers(hdr));
        assertThat(client.fetch("MI-0001").incidentNumber()).isEqualTo("INC0010");

        server.reset();
        server.expect(requestTo(containsString("number%3DINC9999")))
                .andRespond(withSuccess("{\"result\":[]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.fetch("INC9999")).isInstanceOf(NotFoundException.class);

        // Patch 200, 403 -> Conflict, 400 -> BadRequest
        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andExpect(requestTo(containsString("/api/now/table/incident/sn-mi-1")))
                .andRespond(withSuccess(miJson, MediaType.APPLICATION_JSON));
        assertThat(client.patch("sn-mi-1", Map.of("u_major_incident_state", "MITIGATING")).miStatus()).isEqualTo("DECLARED");

        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"detail\":\"Invalid MI state transition\"}}"));
        assertThatThrownBy(() -> client.patch("sn-mi-1", Map.of("u_major_incident_state", "CLOSED")))
                .isInstanceOf(ConflictException.class);

        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).body("Malformed payload"));
        assertThatThrownBy(() -> client.patch("sn-mi-1", Map.of()))
                .isInstanceOf(BadRequestException.class);

        // Timeline parsing
        server.reset();
        server.expect(requestTo(containsString("/api/now/table/sys_journal_field")))
                .andRespond(withSuccess("""
                        {"result":[
                          {"sys_id":"t1","value":"[MI-TIMELINE][STATUS_CHANGE] Moved to Mitigating","sys_created_by":"mohit","sys_created_on":"2026-12-01 09:10:00"},
                          {"sys_id":"t2","value":"[MI-TIMELINE][UPDATE] Bridge active","sys_created_by":"priya","sys_created_on":"2026-12-01 09:12:00"},
                          {"sys_id":"t3","value":"   ","sys_created_by":"sys","sys_created_on":"2026-12-01 09:13:00"}
                        ]}
                        """, MediaType.APPLICATION_JSON));
        List<SnTimelineEntry> timeline = client.fetchTimeline("sn-mi-1");
        assertThat(timeline).hasSize(2);
        assertThat(timeline.get(0).entryType()).isEqualTo("STATUS_CHANGE");
        assertThat(timeline.get(0).text()).isEqualTo("Moved to Mitigating");
        assertThat(timeline.get(1).entryType()).isEqualTo("UPDATE");
    }
}
