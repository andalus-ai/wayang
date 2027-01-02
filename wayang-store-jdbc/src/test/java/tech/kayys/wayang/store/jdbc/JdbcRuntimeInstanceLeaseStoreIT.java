package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.integration.RuntimeInstanceLease;

class JdbcRuntimeInstanceLeaseStoreIT {
    private static final Instant T0 = Instant.parse("2027-01-01T00:00:00Z");

    @Test
    void acquisitionRenewalExpiryAndFencingAreAtomicAcrossOwners() {
        var store = store();
        if (store == null) return;
        String runtime = "camel-" + UUID.randomUUID();
        var first = store.acquire(runtime, "process-a", T0, T0.plusSeconds(30)).orElseThrow();
        assertTrue(store.acquire(runtime, "process-b", T0.plusSeconds(10), T0.plusSeconds(40)).isEmpty());
        var renewed = store.renew(first, T0.plusSeconds(20), T0.plusSeconds(50)).orElseThrow();
        assertTrue(store.renew(first, T0.plusSeconds(21), T0.plusSeconds(51)).isPresent(),
                "renewal keeps the same owner and fencing token until a takeover occurs");
        assertTrue(store.findExpired(T0.plusSeconds(50)).isEmpty());
        assertEquals(1, store.findExpired(T0.plusSeconds(51)).size());

        var second = store.acquire(runtime, "process-b", T0.plusSeconds(51), T0.plusSeconds(81)).orElseThrow();
        assertEquals(renewed.fencingToken() + 1, second.fencingToken());
        assertFalse(store.release(renewed, T0.plusSeconds(52)),
                "a stale owner must not release a successor's lease");
        assertTrue(store.release(second, T0.plusSeconds(53)));
        var third = store.acquire(runtime, "process-c", T0.plusSeconds(54), T0.plusSeconds(84)).orElseThrow();
        assertEquals(second.fencingToken() + 1, third.fencingToken(),
                "release must not reset the monotonic fencing sequence");
    }

    private static JdbcRuntimeInstanceLeaseStore store() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return null;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        return new JdbcRuntimeInstanceLeaseStore(dataSource);
    }
}
