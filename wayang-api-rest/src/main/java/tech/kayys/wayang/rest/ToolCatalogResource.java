package tech.kayys.wayang.rest;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import tech.kayys.wayang.runtime.ToolType;

/** The tool types an agent or skill can use (every registered connector, with the metadata Wayang and extensions contribute). Read-only. */
@Path("/api/v1/catalog/tools")
@Produces(MediaType.APPLICATION_JSON)
public class ToolCatalogResource {

    @Inject
    ConnectorsConfig connectors;

    @GET
    public List<ToolType> list() {
        return connectors.toolTypes();
    }
}
