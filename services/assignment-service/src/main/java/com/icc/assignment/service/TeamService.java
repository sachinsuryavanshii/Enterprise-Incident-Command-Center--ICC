package com.icc.assignment.service;

import com.icc.assignment.dto.TeamResponse;
import com.icc.assignment.servicenow.ServiceNowIdentityClient;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TeamService {

    private final ServiceNowIdentityClient identityClient;

    /** Creates the team service backed by the ServiceNow identity client. */
    public TeamService(ServiceNowIdentityClient identityClient) {
        this.identityClient = identityClient;
    }

    /** Lists all directory groups mapped to team responses, optionally refreshing the ServiceNow snapshot. */
    public List<TeamResponse> listTeams(boolean refresh) {
        return identityClient.getDirectory(refresh).groups().stream()
                .map(g -> new TeamResponse(
                        g.sysId(),
                        g.name(),
                        g.description(),
                        g.sysId(),
                        g.roles(),
                        g.supportGroup(),
                        g.hasRoleCompliant()))
                .toList();
    }
}
