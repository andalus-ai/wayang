package tech.kayys.wayang.rest;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.project.ReleaseRecordStatus;

/** Tenant/project-scoped release history and explicit retirement operations. */
@Path("/api/v1/projects/{id}/releases")
@Produces(MediaType.APPLICATION_JSON)
@Blocking
public class ReleaseHistoryResource {

    @Inject
    ReleaseConfig releases;
    @Inject
    Principals principals;

    @GET
    public List<ReleaseRecordStatus> list(@PathParam("id") String projectId,
            @QueryParam("limit") @DefaultValue("50") int limit) {
        return releases.service().history(principals.current(), projectId, limit);
    }

    @GET
    @Path("{releaseId}/download")
    @Produces("application/zip")
    public jakarta.ws.rs.core.Response download(@PathParam("id") String projectId,
            @PathParam("releaseId") String releaseId) {
        var archive = releases.service().download(principals.current(), projectId, releaseId);
        var response = jakarta.ws.rs.core.Response.ok(archive.zip())
                .header("Content-Type", "application/zip")
                .header("Content-Disposition", "attachment; filename=\"" + archive.filename() + "\"")
                .header("Cache-Control", "private, no-store")
                .header("X-Wayang-Release-Id", archive.releaseId())
                .header("X-Wayang-Release-Sha256", archive.sha256());
        if (archive.publicSignature() != null) {
            response.header("X-Wayang-Release-Signature-Ed25519", archive.publicSignature())
                    .header("X-Wayang-Release-Key-Id", archive.keyId());
        }
        return response.build();
    }

    @POST
    @Path("{releaseId}/retire")
    public ReleaseRecordStatus retire(@PathParam("id") String projectId,
            @PathParam("releaseId") String releaseId) {
        return releases.service().retire(principals.current(), projectId, releaseId);
    }
}
