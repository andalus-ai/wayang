package tech.kayys.wayang.rest;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.DefinitionSummary;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.StoredDefinition;

/**
 * Generic persistence endpoints for registered definition types. The legacy
 * {@link DefinitionResource} routes remain unchanged for built-in enum kinds.
 */
@Path("/api/v1/typed-definitions")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class TypedDefinitionResource {

    @Inject
    WayangApi api;
    @Inject
    Principals principals;

    @GET
    public List<DefinitionSummary> list(@QueryParam("apiVersion") String apiVersion,
            @QueryParam("projectId") String projectId) {
        return api.listTyped(principals.current(), apiVersion, projectId);
    }

    @GET
    @Path("{id}/draft")
    public StoredDefinition draft(@QueryParam("apiVersion") String apiVersion, @PathParam("id") String id) {
        return api.getTypedDraft(principals.current(), apiVersion, id);
    }

    @PUT
    @Path("{id}/draft")
    public StoredDefinition save(@QueryParam("apiVersion") String apiVersion, @PathParam("id") String id,
            @HeaderParam("If-Match") String ifMatch, Map<String, Object> doc) {
        return api.saveTypedDraft(principals.current(), apiVersion, id, doc, revision(ifMatch));
    }

    @DELETE
    @Path("{id}/draft")
    public Response delete(@QueryParam("apiVersion") String apiVersion, @PathParam("id") String id) {
        return api.deleteTypedDraft(principals.current(), apiVersion, id) ? Response.noContent().build()
                : Response.status(404).build();
    }

    @POST
    @Path("{id}/publish")
    public StoredDefinition publish(@QueryParam("apiVersion") String apiVersion, @PathParam("id") String id) {
        return api.publishTyped(principals.current(), apiVersion, id);
    }

    @GET
    @Path("{id}/versions/latest")
    public StoredDefinition latest(@QueryParam("apiVersion") String apiVersion, @PathParam("id") String id) {
        return api.getTypedVersion(principals.current(), apiVersion, id, null);
    }

    @GET
    @Path("{id}/versions/{version}")
    public StoredDefinition version(@QueryParam("apiVersion") String apiVersion, @PathParam("id") String id,
            @PathParam("version") int version) {
        return api.getTypedVersion(principals.current(), apiVersion, id, version);
    }

    private static Long revision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) return null;
        try {
            return Long.parseLong(ifMatch.replace("\"", "").trim());
        } catch (NumberFormatException e) {
            throw tech.kayys.wayang.api.ApiException.badRequest("If-Match must be the draft revision number");
        }
    }
}
