package tech.kayys.wayang.adapter.gamelan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.embed.ReleaseEngine;

class ContextLoaderEngineTest {
    private static final ClassLoader PINNED = new ClassLoader("pinned", null) {
    };

    /** An engine that records the context class loader it was called with. */
    private static ReleaseEngine recording(AtomicReference<ClassLoader> seen) {
        return (ReleaseEngine) java.lang.reflect.Proxy.newProxyInstance(ReleaseEngine.class.getClassLoader(), new Class<?>[] {ReleaseEngine.class},
                (proxy, method, args) -> {
                    seen.set(Thread.currentThread().getContextClassLoader());
                    return switch (method.getName()) {
                        case "processIds" -> Set.of("loan");
                        case "start" -> throw new ReleaseEngine.Unavailable("down");
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }

    @Test
    void aCallRunsWithThePinnedLoaderAndTheThreadsOwnIsRestored() {
        var seen = new AtomicReference<ClassLoader>();
        ReleaseEngine engine = ContextLoaderEngine.pin(recording(seen), PINNED);
        ClassLoader own = Thread.currentThread().getContextClassLoader();
        assertEquals(Set.of("loan"), engine.processIds());
        assertSame(PINNED, seen.get(), "the call saw the pinned loader");
        assertSame(own, Thread.currentThread().getContextClassLoader(), "the thread's own loader is back");
    }

    @Test
    void anExceptionOfTheEngineIsRethrownAsItIsAndTheLoaderIsStillRestored() {
        var seen = new AtomicReference<ClassLoader>();
        ReleaseEngine engine = ContextLoaderEngine.pin(recording(seen), PINNED);
        ClassLoader own = Thread.currentThread().getContextClassLoader();
        var e = assertThrows(ReleaseEngine.Unavailable.class, () -> engine.start("loan", Map.of()));
        assertEquals("down", e.getMessage());
        assertSame(own, Thread.currentThread().getContextClassLoader());
    }
}
