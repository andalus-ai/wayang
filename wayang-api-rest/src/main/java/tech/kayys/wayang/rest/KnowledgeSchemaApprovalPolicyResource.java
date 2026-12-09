package tech.kayys.wayang.rest;

import java.time.Duration;
import java.time.Clock;
import java.util.List;
import java.util.Set;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicy;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicyVersion;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicyState;
import tech.kayys.wayang.rag.RagException;

/** Tenant-wide immutable approval policy revisions and active policy selection. */
@Path("/api/v1/knowledge/schema-approval-policy")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class KnowledgeSchemaApprovalPolicyResource {
    @Inject
    KnowledgeSchemaGovernanceConfig governance;

    @Inject
    Principals principals;

    @Inject
    Clock clock;

    @GET
    public KnowledgeSchemaApprovalPolicyState active() {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        return governance.approvalPolicyStore().state(principal.tenantId());
    }

    @GET
    @Path("/history")
    public List<KnowledgeSchemaApprovalPolicyVersion> history(@QueryParam("limit") Integer limit) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_READ);
        int bounded = limit == null ? 100 : limit;
        if (bounded < 1 || bounded > 500) throw ApiException.badRequest("policy history limit must be between 1 and 500");
        return governance.approvalPolicyStore().history(principal.tenantId(), bounded);
    }

    @POST
    public KnowledgeSchemaApprovalPolicyState create(PolicyRevisionBody request) {
        Principal principal = require(Permission.KNOWLEDGE_SCHEMA_POLICY_MANAGE);
        if (request == null) throw ApiException.badRequest("approval policy body is required");
        try {
            KnowledgeSchemaApprovalPolicy policy = new KnowledgeSchemaApprovalPolicy(
                    request.requiredApprovals(), Duration.ofSeconds(request.maximumRequestLifetimeSeconds()));
            return governance.approvalPolicyStore().createNext(principal.tenantId(), policy,
                    request.eligibleApprovers(), principal.userId(), request.reason(), clock.instant(), request.expectedGeneration());
            return governance.approvalPolicyStore().state(principal.tenantId());
        } catch (RagException e) {
            if (e.getMessage() != null && e.getMessage().contains("generation is stale")) {
                throw new ApiException(ApiException.Code.CONFLICT, e.getMessage());
            }
            throw new ApiException(ApiException.Code.BAD_REQUEST, e.getMessage());
        }
    }

    private Principal require(Permission permission) {
        Principal principal = principals.current();
        if (!principal.can(permission)) throw ApiException.forbidden(permission);
        return principal;
    }

    public record PolicyRevisionBody(int requiredApprovals, long maximumRequestLifetimeSeconds,
            Set<String> eligibleApprovers, String reason, long expectedGeneration) {
    }
}
