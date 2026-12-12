package tech.kayys.wayang.rest;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;
import tech.kayys.wayang.store.jdbc.JdbcPlatformAuditStore;
import tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveGcStore;

/** Bounded, platform-operator-only controls for non-destructive release archive GC. */
@Path("/api/v1/platform/release-archives/gc")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@Blocking
public class PlatformReleaseArchiveGcResource {
    public record Preview(boolean dryRun, int candidateCount, List<JdbcReleaseArchiveGcStore.Candidate> candidates) {
        public Preview { candidates = List.copyOf(candidates); }
    }
    public record ClaimResult(boolean claimed, JdbcReleaseArchiveGcStore.Claim claim) { }
    public record RecoverySnapshot(int claimCount, List<JdbcReleaseArchiveGcStore.Claim> claims) {
        public RecoverySnapshot { claims = List.copyOf(claims); }
    }
    public record QuarantineInventorySnapshot(boolean complete, int claimCount,
            int filesystemEntries, long filesystemBytesRead, Map<String, Long> classificationCounts) {
        public QuarantineInventorySnapshot { classificationCounts = Map.copyOf(classificationCounts); }
    }

    @Inject PlatformOperatorAuthorizer authorizer;
    @Inject Principals principals;
    @Inject WayangBeans beans;
    @Inject Clock clock;
    @Inject ReleaseConfig releases;

    @POST
    @Path("/preview")
    public Preview preview(@QueryParam("graceBeforeMs") Long graceBeforeMs,
            @QueryParam("limit") Integer requestedLimit) {
        Principal principal = principals.current();
        authorizer.require(principal);
        Instant cutoff = cutoff(graceBeforeMs);
        int limit = limit(requestedLimit);
        JdbcReleaseArchiveGcStore store = store();
        List<JdbcReleaseArchiveGcStore.Candidate> candidates = new PlatformReleaseArchiveGcAuditService(
                audit(), clock).execute(principal.userId(), PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_PREVIEW,
                new PlatformReleaseArchiveGcAuditService.Bounds(limit), () -> {
                    List<JdbcReleaseArchiveGcStore.Candidate> found = store.previewCandidates(cutoff, limit);
                    return new PlatformReleaseArchiveGcAuditService.Result<>(found,
                            Map.of("ELIGIBLE_CANDIDATE", (long) found.size()), true);
                });
        return new Preview(true, candidates.size(), candidates);
    }

    @POST
    @Path("/claims/{digest}")
    public ClaimResult claim(@PathParam("digest") String digest,
            @QueryParam("graceBeforeMs") Long graceBeforeMs) {
        Principal principal = principals.current();
        authorizer.require(principal);
        Instant cutoff = cutoff(graceBeforeMs);
        JdbcReleaseArchiveGcStore store = store();
        return new PlatformReleaseArchiveGcAuditService(audit(), clock).execute(
                principal.userId(), PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_CLAIM,
                new PlatformReleaseArchiveGcAuditService.Bounds(1), () -> {
                    var claim = store.claim(digest, cutoff, principal.userId(), clock.instant());
                    Map<String, Long> counts = new LinkedHashMap<>();
                    counts.put(claim.isPresent() ? "CLAIM_CREATED" : "CLAIM_NOT_ELIGIBLE", 1L);
                    return new PlatformReleaseArchiveGcAuditService.Result<>(
                            new ClaimResult(claim.isPresent(), claim.orElse(null)), counts, true);
                });
    }

    @POST
    @Path("/claims/{digest}/quarantine")
    public QuarantineResult quarantine(@PathParam("digest") String digest, QuarantineRequest request) {
        Principal principal = principals.current();
        authorizer.require(principal);
        String claimToken = request == null ? null : request.claimToken();
        if (claimToken == null || claimToken.isBlank()) {
            throw ApiException.badRequest("claimToken is required");
        }
        final UUID token;
        try { token = UUID.fromString(claimToken); }
        catch (IllegalArgumentException invalid) { throw ApiException.badRequest("claimToken must be a UUID"); }
        if (!"jdbc".equals(beans.storeKind)) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Release archive GC requires wayang.store=jdbc");
        }
        var dataSource = beans.jdbc();
        var service = new PlatformReleaseArchiveGcQuarantineService(dataSource,
                new JdbcPlatformAuditStore(dataSource), java.nio.file.Path.of(releases.archiveDirectory),
                java.nio.file.Path.of(releases.archiveQuarantineDirectory), clock);
        var outcome = service.quarantine(principal.userId(), digest, token);
        return new QuarantineResult(outcome.name(), outcome == tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveQuarantineCoordinator.Outcome.QUARANTINED);
    }

    public record QuarantineRequest(String claimToken) { }
    public record QuarantineResult(String outcome, boolean quarantined) { }


    /** Explicitly releases a retired release owner's archive reference; archive bytes are untouched. */
    @POST
    @Path("/owner-references/release")
    public OwnerReferenceReleaseResult releaseOwnerReference(OwnerReferenceReleaseRequest request) {
        Principal principal = principals.current();
        authorizer.require(principal);
        if (request == null) throw ApiException.badRequest("request body is required");
        requireOwnerReleaseText(request.tenantId(), "tenantId", 128);
        requireOwnerReleaseText(request.projectId(), "projectId", 128);
        requireOwnerReleaseText(request.releaseId(), "releaseId", 128);
        if (request.reason() == null || request.reason().isBlank() || request.reason().length() > 512
                || request.reason().chars().anyMatch(Character::isISOControl)) {
            throw ApiException.badRequest("reason must contain 1-512 printable characters");
        }
        if (!"jdbc".equals(beans.storeKind)) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Release archive owner lifecycle requires wayang.store=jdbc");
        }
        final java.time.Duration minimumRetention;
        try {
            if (releases.archiveOwnerMinimumRetentionDays < 0
                    || releases.archiveOwnerMinimumRetentionDays > 36_500) {
                throw new IllegalArgumentException("configured retention is outside supported bounds");
            }
            minimumRetention = java.time.Duration.ofDays(releases.archiveOwnerMinimumRetentionDays);
        } catch (RuntimeException invalid) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Release archive owner retention policy is invalid");
        }
        var dataSource = beans.jdbc();
        var lifecycle = new tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveOwnerLifecycleStore(
                dataSource, new tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveOwnerLifecycleStore.Policy(
                        minimumRetention));
        var outcome = new PlatformReleaseArchiveGcAuditService(new JdbcPlatformAuditStore(dataSource), clock)
                .execute(principal.userId(), PlatformAuditEvent.Operation.RELEASE_ARCHIVE_OWNER_REFERENCE_RELEASE,
                        new PlatformReleaseArchiveGcAuditService.Bounds(1), () -> {
                            var result = lifecycle.releaseRetiredReleaseReference(request.tenantId(),
                                    request.projectId(), request.releaseId(), principal.userId(),
                                    request.reason(), clock.instant());
                            return new PlatformReleaseArchiveGcAuditService.Result<>(
                                    new OwnerReferenceReleaseResult(result.outcome().name(),
                                            result.retiredAt(), result.releasedAt()),
                                    Map.of(result.outcome().name(), 1L), true);
                        });
        return outcome;
    }

    public record OwnerReferenceReleaseRequest(String tenantId, String projectId,
            String releaseId, String reason) { }
    public record OwnerReferenceReleaseResult(String outcome, Instant retiredAt, Instant releasedAt) { }

    @GET
    @Path("/claims")
    public RecoverySnapshot recovery(@QueryParam("limit") Integer requestedLimit) {
        Principal principal = principals.current();
        authorizer.require(principal);
        int limit = limit(requestedLimit);
        JdbcReleaseArchiveGcStore store = store();
        List<JdbcReleaseArchiveGcStore.Claim> claims = new PlatformReleaseArchiveGcAuditService(
                audit(), clock).execute(principal.userId(), PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_RECOVERY,
                new PlatformReleaseArchiveGcAuditService.Bounds(limit), () -> {
                    List<JdbcReleaseArchiveGcStore.Claim> found = store.listClaims(limit);
                    long quarantined = found.stream().filter(c -> c.state() == JdbcReleaseArchiveGcStore.State.QUARANTINED).count();
                    long claimed = found.size() - quarantined;
                    return new PlatformReleaseArchiveGcAuditService.Result<>(found,
                            Map.of("CLAIMED_PENDING_RECOVERY", claimed, "QUARANTINED_PENDING_POLICY", quarantined), true);
                });
        return new RecoverySnapshot(claims.size(), claims);
    }

    @GET
    @Path("/quarantine-inventory")
    public QuarantineInventorySnapshot quarantineInventory(
            @QueryParam("limit") Integer requestedLimit,
            @QueryParam("maxEntries") Integer requestedEntries,
            @QueryParam("maxBytes") Long requestedBytes) {
        Principal principal = principals.current();
        authorizer.require(principal);
        int limit = limit(requestedLimit);
        int maxEntries = requestedEntries == null ? 100_000 : requestedEntries;
        long maxBytes = requestedBytes == null ? Math.min(releases.archiveMaxBytes, 268_435_456L) : requestedBytes;
        long maxObjectBytes = Math.min(releases.archiveMaxBytes, maxBytes);
        final PlatformReleaseArchiveQuarantineInventoryService.Bounds bounds;
        try {
            bounds = new PlatformReleaseArchiveQuarantineInventoryService.Bounds(
                    limit, maxEntries, maxObjectBytes, maxBytes);
        } catch (IllegalArgumentException invalid) {
            throw ApiException.badRequest(invalid.getMessage());
        }
        if (!"jdbc".equals(beans.storeKind)) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Quarantine inventory requires wayang.store=jdbc");
        }
        var dataSource = beans.jdbc();
        var service = new PlatformReleaseArchiveQuarantineInventoryService(
                new JdbcPlatformAuditStore(dataSource), clock);
        var report = service.reconcile(principal.userId(), bounds, () -> {
            JdbcReleaseArchiveGcStore gc = new JdbcReleaseArchiveGcStore(dataSource);
            List<JdbcReleaseArchiveGcStore.Claim> claims = gc.listClaims(limit + 1);
            boolean claimsComplete = claims.size() <= limit;
            if (!claimsComplete) claims = List.copyOf(claims.subList(0, limit));
            var filesystem = new FileSystemReleaseArchiveQuarantineInventory(
                    java.nio.file.Path.of(releases.archiveQuarantineDirectory),
                    new FileSystemReleaseArchiveQuarantineInventory.Limits(
                            bounds.maxEntries(), bounds.maxObjectBytes(), bounds.maxTotalBytes())).scan();
            return ReleaseArchiveQuarantineInventoryCoordinator.reconcile(claims, filesystem, claimsComplete);
        });
        return new QuarantineInventorySnapshot(report.complete(), report.claims(),
                report.filesystemEntries(), report.filesystemBytesRead(), report.classificationCounts());
    }


    private static void requireOwnerReleaseText(String value, String name, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength
                || value.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.badRequest(name + " is required and must be bounded printable text");
        }
    }

    private JdbcReleaseArchiveGcStore store() {
        if (!"jdbc".equals(beans.storeKind)) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Release archive GC requires wayang.store=jdbc");
        }
        return new JdbcReleaseArchiveGcStore(beans.jdbc());
    }

    private PlatformAuditStore audit() {
        return new JdbcPlatformAuditStore(beans.jdbc());
    }

    private static Instant cutoff(Long value) {
        if (value == null) throw ApiException.badRequest("graceBeforeMs is required");
        try { return Instant.ofEpochMilli(value); }
        catch (RuntimeException invalid) { throw ApiException.badRequest("graceBeforeMs is invalid"); }
    }

    private static int limit(Integer value) {
        int limit = value == null ? 100 : value;
        if (limit < 1 || limit > 1_000) throw ApiException.badRequest("limit must be between 1 and 1000");
        return limit;
    }
}
