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
 * outside the server is called. Body: exactly one of {@code processId}, {@code pipelineId} (with {@code message}) or {@code agentId}, plus {@code input}, {@code connectors}, {@code agents}, {@code waits}...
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
        String process = text(body, "processId");
        String pipeline = text(body, "pipelineId");
        String agent = text(body, "agentId");
        int given = (process == null ? 0 : 1) + (pipeline == null ? 0 : 1) + (agent == null ? 0 : 1);
        if (given != 1) {
            throw ApiException.badRequest("Give exactly one of processId, pipelineId or agentId");
        }
        var service = new TestRunService(api, workspace.service(), Limits.TEST_RUNS);
        var who = principals.current();
        if (process != null) {
            return service.run(who, process, body);
        }
        return pipeline != null ? service.runPipeline(who, pipeline, body) : service.runAgent(who, agent, body);
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) {
            return null;
        }
        if (!(body.get(key) instanceof String s) || s.isBlank()) {
            throw ApiException.badRequest(key + " must be a non-empty text");
        }
        return s;
    }
}
