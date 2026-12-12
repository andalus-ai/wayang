package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

class AgentPackageArtifactGarbageCollectorTest {
    private static final Instant NOW = Instant.parse("2026-12-12T00:00:00Z");
    private static final String DIGEST = "a".repeat(64);
    private static final String TOKEN = "fenced-token";

    @Test
    void dryRunScansButNeverClaimsDeletesOrFinalizes() {
        List<String> events = new ArrayList<>();
        AgentPackageArtifactGarbageCollector collector = collector(events, false, true);

        var result = collector.runOnce(true, Duration.ofDays(2), Duration.ofMinutes(2), 10);

        assertTrue(result.dryRun());
        assertEquals(1, result.candidates());
        assertEquals(0, result.deleted());
        assertEquals(List.of("scan"), events);
    }

    @Test
    void successfulPassUsesFencedOrderAndFinalizesOnlyAfterDelete() {
        List<String> events = new ArrayList<>();
        AgentPackageArtifactGarbageCollector collector = collector(events, false, true);

        var result = collector.runOnce(false, Duration.ofDays(2), Duration.ofMinutes(2), 10);

        assertEquals(1, result.deleted());
        assertEquals(0, result.failed());
        assertEquals(List.of("scan", "claim", "begin", "renew", "delete", "finalize"), events);
    }

    @Test
    void storageFailureReleasesLiveClaimAndDoesNotFinalize() {
        List<String> events = new ArrayList<>();
        AgentPackageArtifactGarbageCollector collector = collector(events, true, true);

        var result = collector.runOnce(false, Duration.ofDays(2), Duration.ofMinutes(2), 10);

        assertEquals(1, result.failed());
        assertEquals(0, result.deleted());
        assertTrue(events.contains("release"));
        assertFalse(events.contains("finalize"));
    }

    @Test
    void staleClaimCannotReachStorageOrFinalizer() {
        List<String> events = new ArrayList<>();
        AgentPackageArtifactGarbageCollector collector = collector(events, false, false);

        var result = collector.runOnce(false, Duration.ofDays(2), Duration.ofMinutes(2), 10);

        assertEquals(1, result.skipped());
        assertFalse(events.contains("delete"));
        assertFalse(events.contains("finalize"));
    }

    @Test
    void rejectsUnboundedOrInvalidRunParametersBeforeScanning() {
        List<String> events = new ArrayList<>();
        AgentPackageArtifactGarbageCollector collector = collector(events, false, true);

        assertThrows(IllegalArgumentException.class,
                () -> collector.runOnce(false, Duration.ZERO, Duration.ofMinutes(1), 10));
        assertThrows(IllegalArgumentException.class,
                () -> collector.runOnce(false, Duration.ofDays(1), Duration.ofMillis(500), 10));
        assertThrows(IllegalArgumentException.class,
                () -> collector.runOnce(false, Duration.ofDays(1), Duration.ofMinutes(1), 1_001));
        assertTrue(events.isEmpty());
    }

    private static AgentPackageArtifactGarbageCollector collector(
            List<String> events, boolean failDelete, boolean beginAllowed) {
        var lifecycle = new AgentPackageArtifactCatalog.DigestLifecycle(
                DIGEST, AgentPackageArtifactCatalog.DigestState.AVAILABLE,
                NOW.minus(Duration.ofDays(10)), NOW.minus(Duration.ofDays(5)), null, 0);
        AgentPackageArtifactGcCandidateSource source = (cutoff, limit) -> {
            events.add("scan");
            assertEquals(NOW.minus(Duration.ofDays(2)), cutoff);
            assertEquals(10, limit);
            return List.of(lifecycle);
        };
        AgentPackageArtifactCatalog catalog = (AgentPackageArtifactCatalog) Proxy.newProxyInstance(
                AgentPackageArtifactCatalog.class.getClassLoader(),
                new Class<?>[] { AgentPackageArtifactCatalog.class },
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "claimDigest" -> {
                            events.add("claim");
                            return Optional.of(new AgentPackageArtifactCatalog.DigestClaim(
                                    DIGEST, TOKEN, NOW.plusSeconds(120), 1));
                        }
                        case "beginDigestDeletion" -> {
                            events.add("begin");
                            return beginAllowed;
                        }
                        case "renewDigestClaim" -> {
                            events.add("renew");
                            return true;
                        }
                        case "releaseDigestClaim" -> {
                            events.add("release");
                            return true;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    }
                });
        CollectableAgentPackageArtifactStore store = permit -> {
            events.add("delete");
            assertEquals(DIGEST, permit.sha256());
            assertEquals(TOKEN, permit.claimToken());
            if (failDelete) throw new IllegalStateException("simulated storage failure");
            return CollectableAgentPackageArtifactStore.DeletionOutcome.DELETED;
        };
        AgentPackageArtifactDeletionFinalizer finalizer = (digest, token) -> {
            events.add("finalize");
            assertEquals(DIGEST, digest);
            assertEquals(TOKEN, token);
            return true;
        };
        return new AgentPackageArtifactGarbageCollector(
                catalog, source, store, finalizer, Clock.fixed(NOW, ZoneOffset.UTC));
    }
}
