package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;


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

    @Test
    void concurrentAcquisitionHasExactlyOneOwner() throws Exception {
        var store = store();
        if (store == null) return;
        String runtime = "camel-race-" + UUID.randomUUID();
        var start = new CountDownLatch(1);
        var winners = new AtomicInteger();
        var failures = new AtomicInteger();
        Thread[] contenders = new Thread[8];
        for (int i = 0; i < contenders.length; i++) {
            final String owner = "process-" + i;
            contenders[i] = new Thread(() -> {
                try {
                    start.await();
                    if (store.acquire(runtime, owner, T0, T0.plusSeconds(30)).isPresent()) winners.incrementAndGet();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    failures.incrementAndGet();
                } catch (RuntimeException failure) {
                    failures.incrementAndGet();
                }
            });
            contenders[i].start();
        }
        start.countDown();
        for (Thread contender : contenders) contender.join();
        assertEquals(1, winners.get());
        assertEquals(0, failures.get());
    }

    private static JdbcRuntimeInstanceLeaseStore store() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return null;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        return new JdbcRuntimeInstanceLeaseStore(dataSource);
    }
}
