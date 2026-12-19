package tech.kayys.wayang.rest;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.oauth.ProjectConnectionService;
import tech.kayys.wayang.api.project.ProjectStore;

/** Project-owned aliases to tenant OAuth accounts. The project permission check is enforced by the service. */
@Path("/api/v1/projects/{projectId}/oauth-connections")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class ProjectOAuthResource {

    @Inject
    OAuthConfig oauth;
    @Inject
    ProjectStore projects;
    @Inject
    Principals principals;

    @GET
    public List<ProjectConnectionService.View> list(@PathParam("projectId") String projectId) {
        return service().list(principals.current(), projectId);
    }

    @POST
    public Response bind(@PathParam("projectId") String projectId, Map<String, Object> body) {
        if (body == null) throw ApiException.badRequest("Body required");
        var view = service().bind(principals.current(), projectId, string(body.get("reference")),
                string(body.get("connectionId")));
        return Response.status(Response.Status.CREATED).entity(view).build();
    }

    @DELETE
    @Path("/{reference}")
    public Response delete(@PathParam("projectId") String projectId, @PathParam("reference") String reference) {
        service().delete(principals.current(), projectId, reference);
        return Response.noContent().build();
    }

    private ProjectConnectionService service() {
        return oauth.projectConnections(projects).orElseThrow(
                () -> ApiException.notFound("oauth (needs wayang.secrets.key and wayang.oauth.redirect-uri)"));
    }

    private static String string(Object value) {
        return value instanceof String s ? s : null;
    }
}
