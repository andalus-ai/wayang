package tech.kayys.wayang.adapter.gamelan;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.time.Duration;

import org.junit.jupiter.api.Test;

import tech.kayys.gamelan.engine.workflow.WorkflowDefinitionService;
import tech.kayys.gamelan.engine.workflow.WorkflowRunManager;
import tech.kayys.gamelan.sdk.client.TransportType;

/** The embedded mode builds in-JVM clients from the engine's own services: no endpoint, no key, one client per tenant. */
class GamelanClientsLocalTest {

    private static <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, a) -> {
            throw new UnsupportedOperationException(m.getName());
        }));
    }

    @Test
    void localClientsUseTheLocalTransportAndAreCachedPerTenant() {
        try (var clients = GamelanClients.local(stub(WorkflowRunManager.class), stub(WorkflowDefinitionService.class), Duration.ofSeconds(5))) {
            assertTrue(clients.isLocal());
            var a = clients.apply("tenant-a");
            assertEquals(TransportType.LOCAL, a.config().transport());
            assertEquals("tenant-a", a.config().tenantId());
            assertSame(a, clients.apply("tenant-a"));
            assertNotSame(a, clients.apply("tenant-b"));
        }
    }

    @Test
    void localModeNeedsBothEngineServices() {
        assertThrows(IllegalArgumentException.class, () -> GamelanClients.local(null, stub(WorkflowDefinitionService.class), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> GamelanClients.local(stub(WorkflowRunManager.class), null, Duration.ofSeconds(1)));
    }

    @Test
    void remoteClientsAreNotLocal() {
        try (var clients = new GamelanClients("http://127.0.0.1:1", null, Duration.ofSeconds(1))) {
            assertFalse(clients.isLocal());
        }
    }
}
