package tech.kayys.wayang.rest;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.DefinitionTypeDescriptor;

/** Read-only catalog of trusted, server-registered document types. */
@Path("/api/v1/catalog/definition-types")
@Produces(MediaType.APPLICATION_JSON)
@Blocking
public class DefinitionTypeCatalogResource {

    @Inject
    WayangApi api;

    @GET
    public List<DefinitionTypeDescriptor> list() {
        return api.definitionTypes();
    }
}
