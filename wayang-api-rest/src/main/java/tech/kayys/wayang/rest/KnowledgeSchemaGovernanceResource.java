package tech.kayys.wayang.rest;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.rag.KnowledgeSchema;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalDecision;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalEvent;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalRequest;
import tech.kayys.wayang.rag.KnowledgeSchemaActivationState;
import tech.kayys.wayang.rag.KnowledgeSchemaGovernanceEvent;
import tech.kayys.wayang.rag.KnowledgeSchemaPublication;
import tech.kayys.wayang.rag.RagException;
import tech.kayys.wayang.rag.RelationshipTypeDefinition;

/**
 * Privileged tenant-scoped API for immutable knowledge schema versions and
 * their publication/activation lifecycle. Tenant and actor identity are
 * always taken from the authenticated Principal, never from request payloads.
 */
@Path("/api/v1/knowledge/schemas/{schemaId}")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class KnowledgeSchemaGovernanceResource {

    @Inject
    KnowledgeSchemaGovernanceConfig governance;

    @Inject
    Principals principals;

    @POST
    @Path("/versions")
    public Response register(@PathParam("schemaId") String schemaId, RegisterSchemaRequest request) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_REGISTER);
        if (request == null) throw ApiException.badRequest("schema version body is required");
        try {
            KnowledgeSchema schema = new KnowledgeSchema(schemaId, request.version(),
                    request.entityTypes(), request.relationshipTypes());
            governance.service().register(principal.tenantId(), schema);
            return Response.ok(schema).build();
        } catch (RagException e) {
            throw conflict(e);
        }
    }

    @GET
    @Path("/versions")
    public List<KnowledgeSchema> versions(@PathParam("schemaId") String schemaId) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        return governance.service().versions(principal.tenantId(), schemaId);
    }

    @GET
    @Path("/versions/{version}")
    public Response version(@PathParam("schemaId") String schemaId, @PathParam("version") String version) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        KnowledgeSchema schema = governance.service().schema(principal.tenantId(), schemaId, version)
                .orElseThrow(() -> ApiException.notFound("Knowledge schema version"));
        return Response.ok(schema).build();
    }

    @POST
    @Path("/versions/{version}/approval-requests")
    public KnowledgeSchemaApprovalRequest requestApproval(@PathParam("schemaId") String schemaId,
            @PathParam("version") String version, ApprovalRequestBody request) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_REQUEST_APPROVAL);
        if (request == null) throw ApiException.badRequest("approval request body is required");
        try {
            return governance.approvalService().request(principal.tenantId(), schemaId, version,
                    principal.userId(), request.reason(), request.expiresAt());
        } catch (RagException e) {
            throw conflict(e);
        }
    }

    @GET
    @Path("/approval-requests/{requestId}")
    public KnowledgeSchemaApprovalRequest approvalRequest(@PathParam("schemaId") String schemaId,
            @PathParam("requestId") String requestId) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        KnowledgeSchemaApprovalRequest request = governance.approvalService()
                .find(principal.tenantId(), requestId)
                .filter(item -> item.schemaId().equals(schemaId))
                .orElseThrow(() -> ApiException.notFound("Knowledge schema approval request"));
        return request;
    }

    @POST
    @Path("/approval-requests/{requestId}/decisions")
    public KnowledgeSchemaApprovalRequest decideApproval(@PathParam("schemaId") String schemaId,
            @PathParam("requestId") String requestId, ApprovalDecisionBody request) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_APPROVE);
        if (request == null || request.outcome() == null) {
            throw ApiException.badRequest("approval decision body and outcome are required");
        }
        try {
            KnowledgeSchemaApprovalRequest current = governance.approvalService()
                    .find(principal.tenantId(), requestId)
                    .filter(item -> item.schemaId().equals(schemaId))
                    .orElseThrow(() -> ApiException.notFound("Knowledge schema approval request"));
            return governance.approvalService().decide(principal.tenantId(), current.requestId(),
                    principal.userId(), request.outcome(), request.reason());
        } catch (RagException e) {
            throw conflict(e);
        }
    }

    @GET
    @Path("/approval-requests/{requestId}/history")
    public List<KnowledgeSchemaApprovalEvent> approvalHistory(@PathParam("schemaId") String schemaId,
            @PathParam("requestId") String requestId, @QueryParam("limit") Integer limit) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        KnowledgeSchemaApprovalRequest request = governance.approvalService()
                .find(principal.tenantId(), requestId)
                .filter(item -> item.schemaId().equals(schemaId))
                .orElseThrow(() -> ApiException.notFound("Knowledge schema approval request"));
        int boundedLimit = limit == null ? 100 : limit;
        if (boundedLimit < 1 || boundedLimit > 500) {
            throw ApiException.badRequest("approval history limit must be between 1 and 500");
        }
        return governance.approvalService().history(principal.tenantId(), request.requestId(), boundedLimit);
    }

    @POST
    @Path("/versions/{version}/publish")
    public KnowledgeSchemaPublication publish(@PathParam("schemaId") String schemaId,
            @PathParam("version") String version, PublishRequest request) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_PUBLISH);
        if (request == null) throw ApiException.badRequest("publication body is required");
        try {
            if (request.approvalRequestId() == null || request.approvalRequestId().isBlank()) {
                throw ApiException.badRequest("approvalRequestId is required; schema publication requires an approved request");
            }
            var approval = governance.approvalService().find(principal.tenantId(), request.approvalRequestId())
                    .orElseThrow(() -> ApiException.notFound("Knowledge schema approval request"));
            return governance.service().publishApproved(principal.tenantId(), schemaId, version,
                    request.compatibilityBaseVersion(), principal.userId(), request.reason(), approval);
        } catch (RagException e) {
            throw conflict(e);
        }
    }

    @GET
    @Path("/publications")
    public List<KnowledgeSchemaPublication> publications(@PathParam("schemaId") String schemaId) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        return governance.service().publications(principal.tenantId(), schemaId);
    }

    @GET
    @Path("/activation")
    public KnowledgeSchemaActivationState activation(@PathParam("schemaId") String schemaId) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        return governance.service().activationState(principal.tenantId(), schemaId);
    }

    @POST
    @Path("/versions/{version}/activate")
    public KnowledgeSchemaActivationState activate(@PathParam("schemaId") String schemaId,
            @PathParam("version") String version, TransitionRequest request) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_ACTIVATE);
        if (request == null) throw ApiException.badRequest("activation body is required");
        try {
            return governance.service().activate(principal.tenantId(), schemaId, version,
                    request.expectedGeneration(), principal.userId(), request.reason());
        } catch (RagException e) {
            throw conflict(e);
        }
    }

    @DELETE
    @Path("/activation")
    public KnowledgeSchemaActivationState deactivate(@PathParam("schemaId") String schemaId,
            TransitionRequest request) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_ACTIVATE);
        if (request == null) throw ApiException.badRequest("deactivation body is required");
        try {
            return governance.service().deactivate(principal.tenantId(), schemaId,
                    request.expectedGeneration(), principal.userId(), request.reason());
        } catch (RagException e) {
            throw conflict(e);
        }
    }

    @GET
    @Path("/history")
    public List<KnowledgeSchemaGovernanceEvent> history(@PathParam("schemaId") String schemaId,
            @QueryParam("limit") Integer limit) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        int boundedLimit = limit == null ? 100 : limit;
        if (boundedLimit < 1 || boundedLimit > 500) {
            throw ApiException.badRequest("history limit must be between 1 and 500");
        }
        return governance.service().history(principal.tenantId(), schemaId, boundedLimit);
    }

    @DELETE
    @Path("/approval-requests/{requestId}")
    public KnowledgeSchemaApprovalRequest revokeApproval(@PathParam("schemaId") String schemaId,
            @PathParam("requestId") String requestId, RevokeApprovalBody request) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_REVOKE_APPROVAL);
        if (request == null || request.reason() == null || request.reason().isBlank()) {
            throw ApiException.badRequest("approval revocation reason is required");
        }
        try {
            KnowledgeSchemaApprovalRequest current = governance.approvalService()
                    .find(principal.tenantId(), requestId)
                    .filter(item -> item.schemaId().equals(schemaId))
                    .orElseThrow(() -> ApiException.notFound("Knowledge schema approval request"));
            return governance.approvalService().revoke(principal.tenantId(), current.requestId(),
                    principal.userId(), request.reason());
        } catch (RagException e) {
            throw conflict(e);
        }
    }

    private Principal require(Permission permission) {
        Principal principal = principals.current();
        if (!principal.can(permission)) throw ApiException.forbidden(permission);
        return principal;
    }

    private static ApiException conflict(RagException cause) {
        return new ApiException(ApiException.Code.CONFLICT, cause.getMessage());
    }

    public record RegisterSchemaRequest(String version, Set<String> entityTypes,
            Map<String, RelationshipTypeDefinition> relationshipTypes) {
    }

    public record ApprovalRequestBody(String reason, Instant expiresAt) {
    }

    public record RevokeApprovalBody(String reason) {
    }

    public record ApprovalDecisionBody(KnowledgeSchemaApprovalDecision.Outcome outcome, String reason) {
    }

    public record PublishRequest(String compatibilityBaseVersion, String reason, String approvalRequestId) {
        public PublishRequest(String compatibilityBaseVersion, String reason) {
            this(compatibilityBaseVersion, reason, null);
        }
    }

    public record TransitionRequest(long expectedGeneration, String reason) {
    }
}
