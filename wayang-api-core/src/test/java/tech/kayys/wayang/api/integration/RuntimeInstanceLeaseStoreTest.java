package tech.kayys.wayang.api.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class RuntimeInstanceLeaseStoreTest {
    private static final Instant T0 = Instant.parse("2027-01-01T00:00:00Z");

    @Test
    void liveLeaseCannotBeStolenAndExpiredTakeoverIncrementsFence() {
        var store = new RuntimeInstanceLeaseStore.InMemory();
        var first = store.acquire("camel-a", "process-a", T0, T0.plusSeconds(10)).orElseThrow();
        assertTrue(store.acquire("camel-a", "process-b", T0.plusSeconds(5), T0.plusSeconds(15)).isEmpty());
        assertTrue(store.renew(first, T0.plusSeconds(8), T0.plusSeconds(18)).isPresent());
        assertTrue(store.renew(first, T0.plusSeconds(18), T0.plusSeconds(28)).isEmpty(),
                "an expired lease cannot be revived by its former owner");
        var second = store.acquire("camel-a", "process-b", T0.plusSeconds(18), T0.plusSeconds(28)).orElseThrow();
        assertEquals(first.fencingToken() + 1, second.fencingToken());
        assertFalse(store.release(first, T0.plusSeconds(19)), "a stale owner cannot release a successor");
        assertTrue(store.release(second, T0.plusSeconds(20)));
        assertEquals(1, store.findExpired(T0.plusSeconds(20)).size());
        var third = store.acquire("camel-a", "process-c", T0.plusSeconds(21), T0.plusSeconds(31)).orElseThrow();
        assertEquals(second.fencingToken() + 1, third.fencingToken());
    }

    @Test
    void validatesLeaseIdentityAndTimeBounds() {
        var store = new RuntimeInstanceLeaseStore.InMemory();
        assertThrows(IllegalArgumentException.class,
                () -> store.acquire("camel-a", "process-a", T0, T0));
        assertThrows(IllegalArgumentException.class,
                () -> new RuntimeInstanceLease("camel-a", "process-a", 0, T0, T0.plusSeconds(1)));
    }
}
