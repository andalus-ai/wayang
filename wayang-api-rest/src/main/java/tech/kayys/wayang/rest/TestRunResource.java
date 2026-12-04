package tech.kayys.wayang.rest;

import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.testrun.TestRunService;

/**
 * "Test run" for the Studio: runs a process draft against mocks only and returns the step trace. Nothing is stored and nothing
 * outside the server is called. Body: {@code processId}, {@code input}, {@code connectors}, {@code agents}, {@code waits}...
 * (see {@link TestRunService#run}).
 */
@Path("/api/v1/test-runs")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class TestRunResource {

    @Inject
    WayangApi api;
    @Inject
    WorkspaceConfig workspace;
    @Inject
    Principals principals;

    @POST
    public Map<String, Object> run(Map<String, Object> body) {
        if (body == null || !(body.get("processId") instanceof String id) || id.isBlank()) {
            throw ApiException.badRequest("processId is required");
        }
        return new TestRunService(api, workspace.service(), Limits.TEST_RUNS).run(principals.current(), id, body);
    }
}
