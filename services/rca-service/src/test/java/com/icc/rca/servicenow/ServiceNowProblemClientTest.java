package com.icc.rca.servicenow;

import com.icc.common.error.BadRequestException;
import com.icc.common.error.ConflictException;
import com.icc.common.error.NotFoundException;
import com.icc.rca.dto.ProblemDetailResponse.LinkedIncidentSummary;
import com.icc.rca.dto.ProblemMetadataResponse;
import com.icc.rca.servicenow.ServiceNowProblemClient.PagedProblems;
import com.icc.rca.servicenow.ServiceNowProblemClient.SnProblemJournalEntry;
import com.icc.rca.servicenow.ServiceNowProblemClient.SnProblemRecord;
import com.icc.rca.servicenow.ServiceNowProblemClient.SnProblemTaskRecord;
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

/** Unit and MockRestServiceServer tests for {@link ServiceNowProblemClient}. */
class ServiceNowProblemClientTest {

    /** Verifies mock-mode stub responses and static state code mappers across all states. */
    @Test
    void mockModeAndStaticStateMappersCoverAllPaths() {
        ServiceNowProblemProperties props = new ServiceNowProblemProperties();
        props.setMockMode(true);
        ServiceNowProblemClient client = new ServiceNowProblemClient(props, RestClient.builder());

        assertThat(client.createProblem(Map.of("short_description", "S", "description", "D")).number()).isEqualTo("PRB0010001");
        assertThat(client.patchProblem("sn-1", Map.of()).sysId()).isEqualTo("sn-1");
        client.linkIncidentToProblem("inc-1", "sn-1");
        assertThat(client.queryProblems("", 0, 10).items()).isEmpty();
        assertThat(client.fetchLinkedIncidents("sn-1", null)).isEmpty();
        assertThat(client.fetchComments("sn-1")).isEmpty();
        client.addComment("sn-1", "WORK_NOTE", "Note");
        assertThat(client.transitionProblem("sn-1", "103", "u1", "notes").sysId()).isEqualTo("sn-1");
        assertThat(client.transitionTask("t1", "157", "done").statusLabel()).isEqualTo("Closed");
        assertThat(client.fetchTasksForProblem("sn-1")).isEmpty();
        assertThat(client.countOpenTasks()).isZero();
        assertThat(client.createTask(Map.of("problem", "sn-1")).number()).isEqualTo("PTASK0010001");
        assertThat(client.patchTask("t1", Map.of()).stateCode()).isEqualTo("157");
        assertThat(client.metadata().problemStates()).isNotEmpty();

        assertThat(ServiceNowProblemClient.toServiceNowProblemState(null)).isEqualTo("101");
        assertThat(ServiceNowProblemClient.toServiceNowProblemState("ROOT_CAUSE_ANALYSIS")).isEqualTo("103");
        assertThat(ServiceNowProblemClient.toServiceNowProblemState("FIX_IN_PROGRESS")).isEqualTo("104");
        assertThat(ServiceNowProblemClient.toServiceNowProblemState("CLOSED")).isEqualTo("107");
        assertThat(ServiceNowProblemClient.toServiceNowTaskState("IN_PROGRESS")).isEqualTo("154");
        assertThat(ServiceNowProblemClient.toServiceNowTaskState("DONE")).isEqualTo("157");
    }

    /** Verifies live HTTP Problem/task CRUD, workflow transitions, metadata caching, and error translation. */
    @Test
    void liveModeHandlesProblemsTasksWorkflowEndpointsMetadataCachingAndErrors() {
        ServiceNowProblemProperties props = new ServiceNowProblemProperties();
        props.setEnabled(true);
        props.setMockMode(false);
        props.setInstanceUrl("https://sn.test.local/");
        props.setUsername("sn_api");
        props.setPassword("sn_pass");
        props.setProblemWorkflowBaseUri("api/2320356/icc_problem/");

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient.Builder spyBuilder = spy(builder);
        doReturn(spyBuilder).when(spyBuilder).requestFactory(any());
        ServiceNowProblemClient client = new ServiceNowProblemClient(props, spyBuilder);

        String prbJson = """
                {"result":{
                  "sys_id":{"value":"sn-prb-1"},
                  "number":{"value":"PRB0010050"},
                  "short_description":{"value":"BGP Flap"},
                  "description":{"value":"Core router flap"},
                  "state":{"value":"103","display_value":"Root Cause Analysis"},
                  "cause_notes":{"value":"<p>Faulty optic</p>"},
                  "workaround":{"value":"<p>Failover</p>"},
                  "u_root_cause_category":{"value":"Network"},
                  "first_reported_by_task":{"value":"sn-inc-1","display_value":"INC001"},
                  "first_reported_by_task.u_major_incident_number":{"value":"MI-0001"},
                  "major_problem":{"value":"true"},
                  "sys_created_on":{"value":"2026-12-01 09:00:00"},
                  "sys_updated_on":{"value":"2026-12-01 09:15:00"}
                }}
                """;

        // createProblem + stripHtml + linkIncidentToProblem
        server.expect(method(HttpMethod.POST))
                .andExpect(requestTo(containsString("/api/now/table/problem?")))
                .andRespond(withSuccess(prbJson, MediaType.APPLICATION_JSON));
        SnProblemRecord created = client.createProblem(Map.of("short_description", "BGP Flap"));
        assertThat(created.causeNotes()).isEqualTo("Faulty optic");
        assertThat(created.stateLabel()).isEqualTo("Root Cause Analysis");
        assertThat(created.majorProblem()).isTrue();

        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andExpect(requestTo(containsString("/api/now/table/incident/sn-inc-1")))
                .andRespond(withSuccess("{\"result\":{}}", MediaType.APPLICATION_JSON));
        client.linkIncidentToProblem("sn-inc-1", "sn-prb-1");

        // fetchProblem by sysId 404 & by PRB number
        server.reset();
        server.expect(requestTo(containsString("/api/now/table/problem/missing")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> client.fetchProblem("missing")).isInstanceOf(NotFoundException.class);

        server.reset();
        HttpHeaders hdr = new HttpHeaders();
        hdr.add("X-Total-Count", "3");
        server.expect(requestTo(containsString("number%3DPRB0010050")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"sn-prb-1"},"number":{"value":"PRB0010050"},"state":{"value":"103"}}]}
                        """, MediaType.APPLICATION_JSON).headers(hdr));
        assertThat(client.fetchProblem("PRB0010050").sysId()).isEqualTo("sn-prb-1");

        // Linked incidents & comments & addComment & live tasks CRUD & countOpenTasks
        server.reset();
        server.expect(requestTo(containsString("/api/now/table/incident?")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"sn-inc-1"},"number":{"value":"INC001"},"short_description":{"value":"Outage"},"state":{"display_value":"In Progress"},"u_major_incident_state":{"value":"DECLARED"},"u_major_incident_number":{"value":"MI-0001"}}]}
                        """, MediaType.APPLICATION_JSON));
        List<LinkedIncidentSummary> linked = client.fetchLinkedIncidents("sn-prb-1", "sn-inc-1");
        assertThat(linked).hasSize(1);

        server.reset();
        server.expect(requestTo(containsString("/api/now/table/sys_journal_field")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":"j1","element":"work_notes","value":"Note text","sys_created_by":"mohit","sys_created_on":"2026-12-01 09:20:00"}]}
                        """, MediaType.APPLICATION_JSON));
        List<SnProblemJournalEntry> comments = client.fetchComments("sn-prb-1");
        assertThat(comments.get(0).type()).isEqualTo("WORK_NOTE");

        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andExpect(requestTo(containsString("/api/now/table/problem/sn-prb-1")))
                .andRespond(withSuccess(prbJson, MediaType.APPLICATION_JSON));
        client.addComment("sn-prb-1", "WORK_NOTE", "Root cause confirmed");

        server.reset();
        server.expect(requestTo(containsString("/api/now/table/problem_task?")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"t1"},"number":{"value":"PTASK1"},"problem":{"value":"sn-prb-1"},"short_description":{"value":"Replace optic"},"assigned_to":{"value":"u-priya","display_value":"Priya"},"due_date":{"value":"2026-12-20"},"state":{"value":"151","display_value":"New"}}]}
                        """, MediaType.APPLICATION_JSON));
        assertThat(client.fetchTasksForProblem("sn-prb-1")).hasSize(1);

        server.reset();
        server.expect(method(HttpMethod.POST))
                .andExpect(requestTo(containsString("/api/now/table/problem_task?")))
                .andRespond(withSuccess("""
                        {"result":{"sys_id":{"value":"t2"},"number":{"value":"PTASK2"},"state":{"value":"151","display_value":"New"}}}
                        """, MediaType.APPLICATION_JSON));
        assertThat(client.createTask(Map.of("problem", "sn-prb-1", "short_description", "Verify link")).number())
                .isEqualTo("PTASK2");

        server.reset();
        server.expect(method(HttpMethod.PATCH))
                .andExpect(requestTo(containsString("/api/now/table/problem_task/t2")))
                .andRespond(withSuccess("""
                        {"result":{"sys_id":{"value":"t2"},"number":{"value":"PTASK2"},"state":{"value":"154","display_value":"Work in Progress"}}}
                        """, MediaType.APPLICATION_JSON));
        assertThat(client.patchTask("t2", Map.of("state", "154")).statusLabel()).isEqualTo("Work in Progress");

        // transitionProblem + transitionTask + error translation (409 / 400)
        server.reset();
        server.expect(method(HttpMethod.POST))
                .andExpect(requestTo(containsString("/api/2320356/icc_problem/problems/sn-prb-1/transition")))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(method(HttpMethod.GET))
                .andExpect(requestTo(containsString("/api/now/table/problem/sn-prb-1")))
                .andRespond(withSuccess(prbJson, MediaType.APPLICATION_JSON));
        assertThat(client.transitionProblem("sn-prb-1", "103", "u-mohit", "Moving to RCA").number())
                .isEqualTo("PRB0010050");

        server.reset();
        server.expect(method(HttpMethod.POST))
                .andExpect(requestTo(containsString("/api/2320356/icc_problem/tasks/t1/transition")))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(method(HttpMethod.GET))
                .andExpect(requestTo(containsString("/api/now/table/problem_task/t1")))
                .andRespond(withSuccess("""
                        {"result":{"sys_id":{"value":"t1"},"number":{"value":"PTASK1"},"state":{"value":"157","display_value":"Closed"}}}
                        """, MediaType.APPLICATION_JSON));
        SnProblemTaskRecord task = client.transitionTask("t1", "157", "Done");
        assertThat(task.statusLabel()).isEqualTo("Closed");

        server.reset();
        server.expect(method(HttpMethod.POST))
                .andExpect(requestTo(containsString("/api/2320356/icc_problem/problems/sn-prb-1/transition")))
                .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"result\":{\"error\":{\"message\":\"Open tasks exist\"}}}"));
        assertThatThrownBy(() -> client.transitionProblem("sn-prb-1", "107", null, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Open tasks exist");

        server.reset();
        server.expect(method(HttpMethod.POST))
                .andExpect(requestTo(containsString("/api/now/table/problem?")))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).body("bad payload"));
        assertThatThrownBy(() -> client.createProblem(Map.of()))
                .isInstanceOf(BadRequestException.class);

        // countOpenTasks & metadata cache
        server.reset();
        HttpHeaders taskHdr = new HttpHeaders();
        taskHdr.add("X-Total-Count", "7");
        server.expect(requestTo(containsString("/api/now/table/problem_task?")))
                .andRespond(withSuccess("{\"result\":[]}", MediaType.APPLICATION_JSON).headers(taskHdr));
        assertThat(client.countOpenTasks()).isEqualTo(7L);

        server.reset();
        server.expect(requestTo(containsString("name%3Dproblem%5Eelement%3Dstate")))
                .andRespond(withSuccess("{\"result\":[{\"value\":\"101\",\"label\":\"New\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("name%3Dproblem_task%5Eelement%3Dstate")))
                .andRespond(withSuccess("{\"result\":[{\"value\":\"151\",\"label\":\"New\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("name%3Dproblem%5Eelement%3Du_root_cause_category")))
                .andRespond(withSuccess("{\"result\":[{\"value\":\"Network\",\"label\":\"Network\"}]}", MediaType.APPLICATION_JSON));
        ProblemMetadataResponse meta1 = client.metadata();
        ProblemMetadataResponse meta2 = client.metadata();
        assertThat(meta2).isSameAs(meta1);
        server.verify();
    }
}
