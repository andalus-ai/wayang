package tech.kayys.wayang.agent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Explicitly-invoked, bounded Agent Package GC coordinator.
 * No scheduler or automatic startup hook is installed.
 */
public final class AgentPackageArtifactGarbageCollector {
    private final AgentPackageArtifactCatalog catalog;
    private final AgentPackageArtifactGcCandidateSource candidates;
    private final CollectableAgentPackageArtifactStore store;
    private final AgentPackageArtifactDeletionFinalizer finalizer;
    private final Clock clock;

    public AgentPackageArtifactGarbageCollector(AgentPackageArtifactCatalog catalog,
            AgentPackageArtifactGcCandidateSource candidates,
            CollectableAgentPackageArtifactStore store,
            AgentPackageArtifactDeletionFinalizer finalizer) {
        this(catalog, candidates, store, finalizer, Clock.systemUTC());
    }

    AgentPackageArtifactGarbageCollector(AgentPackageArtifactCatalog catalog,
            AgentPackageArtifactGcCandidateSource candidates,
            CollectableAgentPackageArtifactStore store,
            AgentPackageArtifactDeletionFinalizer finalizer, Clock clock) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.candidates = Objects.requireNonNull(candidates, "candidates");
        this.store = Objects.requireNonNull(store, "store");
        this.finalizer = Objects.requireNonNull(finalizer, "finalizer");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Dry-run is read-only; actual runs require a positive grace period and bounded lease/batch. */
    public RunResult runOnce(boolean dryRun, Duration gracePeriod, Duration leaseDuration, int batchSize) {
        if (gracePeriod == null || gracePeriod.isNegative() || gracePeriod.isZero()) {
            throw new IllegalArgumentException("A positive artifact GC grace period is required");
        }
        if (leaseDuration == null || leaseDuration.compareTo(Duration.ofSeconds(1)) < 0
                || leaseDuration.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("Artifact GC lease must be between 1 second and 1 hour");
        }
        if (batchSize < 1 || batchSize > 1_000) {
            throw new IllegalArgumentException("Artifact GC batch size must be between 1 and 1000");
        }
        Instant eligibleBefore = clock.instant().minus(gracePeriod);
        List<AgentPackageArtifactCatalog.DigestLifecycle> found =
                candidates.findCandidates(eligibleBefore, batchSize);
        if (dryRun) return new RunResult(true, found.size(), 0, 0, 0, List.of());

        int deleted = 0;
        int skipped = 0;
        int failed = 0;
        List<String> diagnostics = new ArrayList<>();
        for (AgentPackageArtifactCatalog.DigestLifecycle candidate : found) {
            String digest = candidate.sha256();
            AgentPackageArtifactCatalog.DigestClaim claim = null;
            try {
                var claimed = catalog.claimDigest(digest, eligibleBefore, leaseDuration);
                if (claimed.isEmpty()) {
                    skipped++;
                    continue;
                }
                claim = claimed.get();
                if (!catalog.beginDigestDeletion(digest, claim.claimToken())) {
                    catalog.releaseDigestClaim(digest, claim.claimToken(), "Deletion transition rejected");
                    skipped++;
                    continue;
                }
                if (!catalog.renewDigestClaim(digest, claim.claimToken(), leaseDuration)) {
                    skipped++;
                    continue;
                }
                store.delete(ArtifactDeletionPermit.fromClaim(claim));
                if (!finalizer.finalizeDeletion(digest, claim.claimToken())) {
                    skipped++;
                    continue;
                }
                deleted++;
            } catch (RuntimeException failure) {
                failed++;
                if (diagnostics.size() < 20) diagnostics.add(digest + ": " + safeMessage(failure));
                if (claim != null) {
                    try {
                        catalog.releaseDigestClaim(digest, claim.claimToken(), safeMessage(failure));
                    } catch (RuntimeException ignored) {
                        // Expired/superseded claims are intentionally left for lease recovery.
                    }
                }
            }
        }
        return new RunResult(false, found.size(), deleted, skipped, failed, diagnostics);
    }

    private static String safeMessage(RuntimeException failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) return failure.getClass().getSimpleName();
        message = message.replaceAll("[\\r\\n\\p{Cntrl}]", " ").trim();
        return message.length() > 512 ? message.substring(0, 512) : message;
    }

    public record RunResult(boolean dryRun, int candidates, int deleted, int skipped,
            int failed, List<String> diagnostics) {
        public RunResult {
            if (candidates < 0 || deleted < 0 || skipped < 0 || failed < 0) {
                throw new IllegalArgumentException("Invalid artifact GC run counters");
            }
            diagnostics = List.copyOf(diagnostics);
        }
    }
}
