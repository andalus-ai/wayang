package tech.kayys.wayang.rest;

import java.time.Clock;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalPolicy;
import tech.kayys.wayang.rag.KnowledgeSchemaApprovalService;
import tech.kayys.wayang.rag.KnowledgeSchemaGovernancePolicy;
import tech.kayys.wayang.rag.KnowledgeSchemaGovernanceService;
import tech.kayys.wayang.store.jdbc.JdbcKnowledgeSchemaRegistry;
import tech.kayys.wayang.store.jdbc.JdbcTenantKnowledgeSchemaGovernanceStore;
import tech.kayys.wayang.store.jdbc.JdbcTenantKnowledgeSchemaApprovalStore;

/**
 * Wires schema governance to the durable tenant-scoped PostgreSQL stores.
 * Governance is intentionally unavailable in the process-local memory profile:
 * schema approvals must not disappear on restart or differ between replicas.
 */
@ApplicationScoped
public class KnowledgeSchemaGovernanceConfig {

    @ConfigProperty(name = "wayang.store", defaultValue = "memory")
    String storeKind;

    @ConfigProperty(name = "wayang.knowledge.schema.governance.require-distinct-actors", defaultValue = "true")
    boolean requireDistinctActors;

    @Inject
    WayangBeans beans;

    @Inject
    Clock clock;

    private volatile KnowledgeSchemaGovernanceService service;
    private volatile KnowledgeSchemaApprovalService approvalService;

    public KnowledgeSchemaApprovalService approvalService() {
        if (!"jdbc".equals(storeKind)) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Knowledge schema approvals require wayang.store=jdbc and a configured PostgreSQL datasource");
        }
        KnowledgeSchemaApprovalService current = approvalService;
        if (current == null) {
            synchronized (this) {
                current = approvalService;
                if (current == null) {
                    var dataSource = beans.jdbc();
                    current = new KnowledgeSchemaApprovalService(
                            new JdbcKnowledgeSchemaRegistry(dataSource),
                            new JdbcTenantKnowledgeSchemaApprovalStore(dataSource), clock,
                            KnowledgeSchemaApprovalPolicy.secureDefaults());
                    approvalService = current;
                }
            }
        }
        return current;
    }

    public KnowledgeSchemaGovernanceService service() {
        if (!"jdbc".equals(storeKind)) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Knowledge schema governance requires wayang.store=jdbc and a configured PostgreSQL datasource");
        }
        KnowledgeSchemaGovernanceService current = service;
        if (current == null) {
            synchronized (this) {
                current = service;
                if (current == null) {
                    var dataSource = beans.jdbc();
                    current = new KnowledgeSchemaGovernanceService(
                            new JdbcKnowledgeSchemaRegistry(dataSource),
                            new JdbcTenantKnowledgeSchemaGovernanceStore(dataSource), clock,
                            new KnowledgeSchemaGovernancePolicy(requireDistinctActors));
                    service = current;
                }
            }
        }
        return current;
    }
}
