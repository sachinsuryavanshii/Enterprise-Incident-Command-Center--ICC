package com.icc.assignment.servicenow;

import com.icc.assignment.servicenow.ServiceNowIdentityClient.SnDirectorySnapshot;
import com.icc.assignment.servicenow.ServiceNowIdentityClient.SnUserRecord;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

class ServiceNowIdentityClientTest {

    /** Verifies mock-mode authentication validation and snapshot caching behavior across refresh flags. */
    @Test
    void mockModeAuthenticatesDemoUsersAndCachesDirectorySnapshot() {
        ServiceNowIdentityProperties props = new ServiceNowIdentityProperties();
        props.setMockMode(true);
        props.setCacheTtlSeconds(60);

        ServiceNowIdentityClient client = new ServiceNowIdentityClient(props, RestClient.builder());

        assertThat(client.authenticateAndFetchUser("", "iccDemo@2026")).isEmpty();
        assertThat(client.authenticateAndFetchUser("priya.nair@icc.com", "wrong")).isEmpty();
        assertThat(client.authenticateAndFetchUser("unknown@icc.com", "iccDemo@2026")).isEmpty();

        Optional<SnUserRecord> priya = client.authenticateAndFetchUser("  priya.nair@icc.com ", "iccDemo@2026");
        assertThat(priya).isPresent();
        assertThat(priya.get().primaryGroupName()).isEqualTo("Service Desk");
        assertThat(priya.get().roles()).contains("itil");

        SnDirectorySnapshot snap1 = client.getDirectory(false);
        SnDirectorySnapshot snap2 = client.getDirectory(false);
        assertThat(snap1.fromMock()).isTrue();
        assertThat(snap1.users()).hasSize(7);
        assertThat(snap2).isSameAs(snap1);

        SnDirectorySnapshot snap3 = client.getDirectory(true);
        assertThat(snap3.users()).hasSize(7);
    }

    /** Verifies live ServiceNow table aggregation, ignored system group filtering, and cache refresh behavior. */
    @Test
    void loadsLiveDirectoryFromServiceNowTablesAndUsesCacheUntilForcedRefresh() {
        ServiceNowIdentityProperties props = liveProps();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient.Builder spyBuilder = spy(builder);
        doReturn(spyBuilder).when(spyBuilder).requestFactory(any());

        ServiceNowIdentityClient client = new ServiceNowIdentityClient(props, spyBuilder);

        expectFullDirectoryLoad(server);

        SnDirectorySnapshot snap = client.getDirectory(false);
        assertThat(snap.fromMock()).isFalse();
        assertThat(snap.users()).hasSize(1);
        assertThat(snap.users().get(0).email()).isEqualTo("priya.nair@icc.com");
        assertThat(snap.users().get(0).groupNames()).containsExactly("Service Desk", "Extra Support");
        assertThat(snap.users().get(0).roles()).contains("itil", "problem_manager");
        assertThat(snap.groups()).extracting("name").doesNotContain("Conditional Script Writer");
        assertThat(snap.roles()).hasSize(2);

        // Cached hit performs zero extra HTTP calls
        SnDirectorySnapshot cached = client.getDirectory(false);
        assertThat(cached).isSameAs(snap);
        server.verify();

        // Forced refresh hits ServiceNow tables again
        server.reset();
        expectFullDirectoryLoad(server);
        SnDirectorySnapshot refreshed = client.getDirectory(true);
        assertThat(refreshed).isNotSameAs(snap);
        server.verify();
    }

    /** Verifies live authentication via cached directory and single-user fallback, and rejection of invalid passwords. */
    @Test
    void authenticatesLiveUserViaDirectoryAndSingleUserFallbackAndRejectsBadPassword() {
        ServiceNowIdentityProperties props = liveProps();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RestClient.Builder spyBuilder = spy(builder);
        doReturn(spyBuilder).when(spyBuilder).requestFactory(any());

        ServiceNowIdentityClient client = new ServiceNowIdentityClient(props, spyBuilder);

        // 1) Valid user in directory + valid basic auth check
        expectFullDirectoryLoad(server);
        server.expect(requestTo(containsString("/api/now/table/sys_user?sysparm_query=sys_id%3Du-priya")))
                .andExpect(header("Authorization", org.hamcrest.Matchers.startsWith("Basic ")))
                .andRespond(withSuccess("{\"result\":[{\"sys_id\":\"u-priya\"}]}", MediaType.APPLICATION_JSON));

        Optional<SnUserRecord> ok = client.authenticateAndFetchUser("priya.nair@icc.com", "secret123");
        assertThat(ok).isPresent();
        server.verify();

        // 2) Fallback single user lookup (outside @icc.com) + wrong password (401 from ServiceNow)
        server.reset();
        expectFullDirectoryLoad(server);
        server.expect(requestTo(containsString("/api/now/table/sys_user?sysparm_display_value=all")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"u-ext"},"user_name":{"value":"ext.user"},"email":{"value":"ext@partner.org"},"name":{"display_value":"External User"},"active":{"value":"true"},"locked_out":{"value":"false"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_user_grmember")))
                .andRespond(withSuccess("""
                        {"result":[{"group":{"value":"g-sd","display_value":"Service Desk"}},{"group":{"value":"g-ign","display_value":"Conditional Script Writer"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_group_has_role")))
                .andRespond(withSuccess("""
                        {"result":[{"role":{"display_value":"itil"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_user_has_role")))
                .andRespond(withSuccess("""
                        {"result":[{"role":{"display_value":"snc_basic_auth_api_access"}},{"role":{"display_value":"sn_incident_read"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_user?sysparm_query=sys_id%3Du-ext")))
                .andRespond(withUnauthorizedRequest());

        assertThat(client.authenticateAndFetchUser("ext@partner.org", "badpass")).isEmpty();
        server.verify();
    }

    /** Verifies URL normalization, credential configuration checks, and exception when live credentials are missing. */
    @Test
    void throwsWhenLiveCredentialsAreNotConfigured() {
        ServiceNowIdentityProperties props = new ServiceNowIdentityProperties();
        props.setMockMode(false);
        props.setEnabled(true);
        props.setInstanceUrl("https://dev.service-now.com/");
        props.setUsername("");
        props.setPassword("");

        assertThat(props.normalizedBaseUrl()).isEqualTo("https://dev.service-now.com");
        assertThat(props.isCredentialsConfigured()).isFalse();

        ServiceNowIdentityClient client = new ServiceNowIdentityClient(props, RestClient.builder());
        assertThatThrownBy(() -> client.getDirectory(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("credentials are not configured");
    }

    /** Builds configured live-mode ServiceNow properties targeting a test mock server URL. */
    private static ServiceNowIdentityProperties liveProps() {
        ServiceNowIdentityProperties props = new ServiceNowIdentityProperties();
        props.setEnabled(true);
        props.setMockMode(false);
        props.setInstanceUrl("https://sn.test.local/");
        props.setUsername("sn_api");
        props.setPassword("sn_pass");
        props.setCacheTtlSeconds(60);
        return props;
    }

    /** Registers expected ServiceNow Table API HTTP requests and stub responses for a full directory load. */
    private static void expectFullDirectoryLoad(MockRestServiceServer server) {
        server.expect(requestTo(containsString("/api/now/table/sys_user?")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"u-priya"},"user_name":{"value":"priya.nair@icc.com"},"email":{"value":"priya.nair@icc.com"},"name":{"display_value":"Priya Nair"},"active":{"value":"true"},"locked_out":{"value":"false"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_user_group?")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"g-sd"},"name":{"display_value":"Service Desk"},"description":{"display_value":"Desk"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_user_grmember?")))
                .andRespond(withSuccess("""
                        {"result":[
                          {"user":{"value":"u-priya"},"group":{"value":"g-sd","display_value":"Service Desk"}},
                          {"user":{"value":"u-priya"},"group":{"value":"g-extra","display_value":"Extra Support"}},
                          {"user":{"value":"u-priya"},"group":{"value":"g-ignored","display_value":"Conditional Script Writer"}}
                        ]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_user_group?")))
                .andRespond(withSuccess("""
                        {"result":[{"sys_id":{"value":"g-extra"},"name":{"display_value":"Extra Support"},"description":{"display_value":"Extra"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_group_has_role?")))
                .andRespond(withSuccess("""
                        {"result":[{"group":{"value":"g-sd"},"role":{"display_value":"itil"}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_user_has_role?")))
                .andRespond(withSuccess("""
                        {"result":[
                          {"user":{"value":"u-priya"},"role":{"display_value":"snc_basic_auth_api_access"}},
                          {"user":{"value":"u-priya"},"role":{"display_value":"problem_manager"}}
                        ]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/now/table/sys_user_role?")))
                .andRespond(withSuccess("""
                        {"result":[
                          {"sys_id":{"value":"r1"},"name":{"display_value":"itil"},"description":{"display_value":"ITIL"}},
                          {"sys_id":{"value":"r2"},"name":{"display_value":"problem_manager"},"description":{"display_value":"PM"}}
                        ]}
                        """, MediaType.APPLICATION_JSON));
    }
}
