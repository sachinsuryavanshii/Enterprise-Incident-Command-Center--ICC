package com.icc.assignment.service;

import com.icc.assignment.dto.TeamResponse;
import com.icc.assignment.dto.UserPreferenceResponse;
import com.icc.assignment.dto.UserPreferenceResponse.UpdatePreferenceRequest;
import com.icc.assignment.entity.UserPreference;
import com.icc.assignment.health.RbacComplianceHealthIndicator;
import com.icc.assignment.repository.UserPreferenceRepository;
import com.icc.assignment.servicenow.ServiceNowIdentityClient;
import com.icc.assignment.servicenow.ServiceNowIdentityClient.SnDirectorySnapshot;
import com.icc.assignment.servicenow.ServiceNowIdentityClient.SnGroupRecord;
import com.icc.assignment.servicenow.ServiceNowIdentityClient.SnRoleRecord;
import com.icc.assignment.servicenow.ServiceNowIdentityClient.SnUserRecord;
import com.icc.common.audit.AuditService;
import com.icc.common.error.NotFoundException;
import com.icc.common.jwt.JwtClaims;
import com.icc.common.jwt.JwtVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TeamAndPreferenceServiceTest {

    /** Verifies {@link TeamService} maps ServiceNow groups and computes {@code roleCompliant} flags. */
    @Test
    void teamServiceMapsServiceNowGroupsAndComplianceFlag() {
        ServiceNowIdentityClient identityClient = mock(ServiceNowIdentityClient.class);
        SnGroupRecord compliant = new SnGroupRecord("g1", "Network", "Net team", List.of("itil"), true);
        SnGroupRecord missingRole = new SnGroupRecord("g2", "BrokenGroup", "No role", List.of(), true);
        when(identityClient.getDirectory(true)).thenReturn(new SnDirectorySnapshot(
                List.of(), List.of(compliant, missingRole), List.of(), Instant.now(), false));

        TeamService service = new TeamService(identityClient);
        List<TeamResponse> teams = service.listTeams(true);

        assertThat(teams).hasSize(2);
        assertThat(teams.get(0).name()).isEqualTo("Network");
        assertThat(teams.get(0).roleCompliant()).isTrue();
        assertThat(teams.get(1).roleCompliant()).isFalse();
    }

    /** Verifies {@link UserPreferenceService} returns defaults when absent and persists partial or full updates. */
    @Test
    void userPreferenceServiceReturnsDefaultsAndPersistsUpdates() {
        UserPreferenceRepository repo = mock(UserPreferenceRepository.class);
        UserPreferenceService service = new UserPreferenceService(repo);
        JwtClaims caller = new JwtClaims("u-1", "priya@icc.com", "Priya Nair",
                "Service Desk", "g1", List.of("Service Desk"), List.of("g1"), List.of("itil"));

        when(repo.findById("u-1")).thenReturn(Optional.empty());
        UserPreferenceResponse defaults = service.getForUser(caller);
        assertThat(defaults.refreshIntervalSeconds()).isEqualTo(10);
        assertThat(defaults.compactMode()).isFalse();

        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        UserPreferenceResponse created = service.updateForUser(caller,
                new UpdatePreferenceRequest("  incidents ", 30, true));
        assertThat(created.defaultDashboard()).isEqualTo("incidents");
        assertThat(created.refreshIntervalSeconds()).isEqualTo(30);
        assertThat(created.compactMode()).isTrue();

        UserPreference existing = new UserPreference("u-1", "incidents", 30, true);
        when(repo.findById("u-1")).thenReturn(Optional.of(existing));
        UserPreferenceResponse partial = service.updateForUser(caller, new UpdatePreferenceRequest(null, null, null));
        assertThat(partial.defaultDashboard()).isEqualTo("incidents");
        assertThat(partial.refreshIntervalSeconds()).isEqualTo(30);
    }

    /** Verifies {@link RbacComplianceHealthIndicator} reports UP for compliant directories and DOWN on violations or errors. */
    @Test
    void rbacHealthIndicatorReflectsCompliantNonCompliantAndErrorStates() {
        ServiceNowIdentityClient identityClient = mock(ServiceNowIdentityClient.class);
        AuditService auditService = mock(AuditService.class);
        DirectoryComplianceService complianceService = new DirectoryComplianceService(identityClient, auditService);
        RbacComplianceHealthIndicator indicator = new RbacComplianceHealthIndicator(complianceService);

        SnGroupRecord sd = new SnGroupRecord("g1", "Service Desk", "SD", List.of("itil"), true);
        SnUserRecord priya = new SnUserRecord("u1", "priya", "priya@icc.com", "Priya", true, false,
                List.of(sd), List.of("itil"));
        when(identityClient.getDirectory(false)).thenReturn(new SnDirectorySnapshot(
                List.of(priya), List.of(sd), List.of(new SnRoleRecord("r1", "itil", "")), Instant.now(), false));

        var up = indicator.health();
        assertThat(up.getStatus()).isEqualTo(Status.UP);
        assertThat(up.getDetails()).containsEntry("source", "SERVICENOW");

        SnGroupRecord emptyGroup = new SnGroupRecord("g2", "OrphanGroup", "Empty", List.of(), true);
        SnUserRecord noGroupUser = new SnUserRecord("u2", "orphan", "orphan@icc.com", "Orphan", true, false,
                List.of(), List.of());
        when(identityClient.getDirectory(false)).thenReturn(new SnDirectorySnapshot(
                List.of(priya, noGroupUser), List.of(sd, emptyGroup), List.of(), Instant.now(), true));

        var down = indicator.health();
        assertThat(down.getStatus()).isEqualTo(Status.DOWN);
        assertThat(down.getDetails().get("usersWithoutGroup")).asList().containsExactly("orphan@icc.com");
        assertThat(down.getDetails().get("groupsWithoutRole")).asList().containsExactly("OrphanGroup");

        when(identityClient.getDirectory(false)).thenThrow(new RuntimeException("SN unreachable"));
        var err = indicator.health();
        assertThat(err.getStatus()).isEqualTo(Status.DOWN);
        assertThat(err.getDetails()).containsEntry("error", "SN unreachable");
    }

    /** Verifies {@link TokenService} JWT claims round-trip through {@link JwtVerifier} and {@link UserService} throws on unknown users. */
    @Test
    void tokenServiceIssuesJwtVerifiedByCommonJwtVerifierAndUserServiceHandlesMissingUser() {
        String secret = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        TokenService tokenService = new TokenService(secret, 45);
        JwtVerifier verifier = new JwtVerifier(secret);

        SnGroupRecord sd = new SnGroupRecord("g1", "Service Desk", "SD", List.of("itil"), true);
        SnUserRecord priya = new SnUserRecord("u1", "priya.nair@icc.com", "priya.nair@icc.com", "Priya Nair",
                true, false, List.of(sd), List.of("itil"));

        assertThat(tokenService.expirySeconds()).isEqualTo(2700L);
        String jwt = tokenService.createToken(priya);
        JwtClaims parsed = verifier.verify(jwt);
        assertThat(parsed.userSysId()).isEqualTo("u1");
        assertThat(parsed.group()).isEqualTo("Service Desk");
        assertThat(parsed.roles()).containsExactly("itil");

        ServiceNowIdentityClient identityClient = mock(ServiceNowIdentityClient.class);
        when(identityClient.getDirectory(false)).thenReturn(
                new SnDirectorySnapshot(List.of(priya), List.of(sd), List.of(), Instant.now(), true));
        UserService userService = new UserService(identityClient);

        assertThatThrownBy(() -> userService.getMe(
                new JwtClaims("missing-id", "x@icc.com", "Missing", "Service Desk", "g1", List.of("Service Desk"), List.of("g1"), List.of("itil"))))
                .isInstanceOf(NotFoundException.class);
        assertThat(userService.listUsers()).hasSize(1);
    }
}
