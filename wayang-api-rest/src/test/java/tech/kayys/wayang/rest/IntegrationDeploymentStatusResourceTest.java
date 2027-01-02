package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.integration.IntegrationDeploymentRecord;
import tech.kayys.wayang.api.integration.IntegrationDeploymentState;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;
import tech.kayys.wayang.rest.integration.IntegrationRuntimeRegistry;

class IntegrationDeploymentStatusResourceTest {

    private static final Instant CREATED = Instant.parse("2027-01-02T10:00:00Z");
    private static final String DIGEST = "44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a";

    @Test
    void returnsTenantScopedSafeProjectionWithoutInitializingRuntime() {
        IntegrationDeploymentStore.InMemory store = new IntegrationDeploymentStore.InMemory();
        store.reserve(record("deployment-a", "tenant-a"));
        AtomicInteger runtimeLookups = new AtomicInteger();

        IntegrationResource resource = resource(new Principal("tenant-a", "viewer", Set.of(Role.VIEWER)),
                store, runtimeLookups);

        IntegrationDeploymentStatusView view = resource.deploymentStatus("deployment-a");

        assertEquals("deployment-a", view.deploymentId());
        assertEquals("orders", view.integrationId());
        assertEquals("1.0", view.integrationVersion());
        assertEquals(IntegrationDeploymentState.RESERVED, view.state());
        assertEquals(1, view.revision());
        assertEquals(0, runtimeLookups.get());
        assertFalse(view.toString().contains("canonicalDefinitionJson"));
        assertFalse(view.toString().contains("runtimeDeploymentId"));
        assertFalse(view.toString().contains("tenant-a"));
    }

    @Test
    void deploymentOwnedByAnotherTenantIsIndistinguishableFromMissing() {
        IntegrationDeploymentStore.InMemory store = new IntegrationDeploymentStore.InMemory();
        store.reserve(record("deployment-a", "tenant-a"));
        IntegrationResource resource = resource(
                new Principal("tenant-b", "viewer", Set.of(Role.VIEWER)), store, new AtomicInteger());

        ApiException failure = assertThrows(ApiException.class,
                () -> resource.deploymentStatus("deployment-a"));

        assertEquals(ApiException.Code.NOT_FOUND, failure.code());
    }

    @Test
    void callerWithoutIntegrationReadPermissionIsRejectedBeforeStoreLookup() {
        IntegrationDeploymentStore store = new IntegrationDeploymentStore() {
            @Override
            public Reservation reserve(IntegrationDeploymentRecord proposed) {
                throw new AssertionError("store must not be accessed");
            }

            @Override
            public java.util.Optional<IntegrationDeploymentRecord> findByIdentity(
                    String tenantId, String integrationId, String integrationVersion) {
                throw new AssertionError("store must not be accessed");
            }

            @Override
            public java.util.Optional<IntegrationDeploymentRecord> findByDeploymentId(
                    String tenantId, String deploymentId) {
                throw new AssertionError("store must not be accessed");
            }

            @Override
            public int markUnreconciledAsUnknown(Instant processStartedAt, Instant reconciledAt, String reason) {
                throw new AssertionError("store must not be accessed");
            }

            @Override
            public IntegrationDeploymentRecord transition(String tenantId, String deploymentId, long expectedRevision,
                    IntegrationDeploymentState nextState, String runtimeDeploymentId, String failureReason,
                    Instant updatedAt) {
                throw new AssertionError("store must not be accessed");
            }
        };
        IntegrationResource resource = resource(
                new Principal("tenant-a", "unprivileged", Set.of()), store, new AtomicInteger());

        ApiException failure = assertThrows(ApiException.class,
                () -> resource.deploymentStatus("deployment-a"));

        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
    }

    @Test
    void invalidDeploymentIdIsRejected() {
        IntegrationResource resource = resource(
                new Principal("tenant-a", "viewer", Set.of(Role.VIEWER)),
                new IntegrationDeploymentStore.InMemory(), new AtomicInteger());

        ApiException failure = assertThrows(ApiException.class, () -> resource.deploymentStatus(" "));

        assertEquals(ApiException.Code.BAD_REQUEST, failure.code());
    }

    private static IntegrationResource resource(
            Principal principal, IntegrationDeploymentStore store, AtomicInteger runtimeLookups) {
        IntegrationResource resource = new IntegrationResource();
        resource.principals = new Principals() {
            @Override
            public Principal current() {
                return principal;
            }
        };
        resource.deploymentStore = store;
        resource.runtimes = new IntegrationRuntimeRegistry() {
            @Override
            public tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime runtime() {
                runtimeLookups.incrementAndGet();
                throw new AssertionError("read-only status must not resolve runtime");
            }
        };
        resource.runtimeProviderId = "test-provider";
        return resource;
    }

    private static IntegrationDeploymentRecord record(String deploymentId, String tenantId) {
        return new IntegrationDeploymentRecord(
                deploymentId, tenantId, "orders", "1.0", 1, DIGEST, "{}",
                "test-provider", null, null, IntegrationDeploymentState.RESERVED, 1,
                CREATED, CREATED, null);
    }
}
