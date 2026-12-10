package tech.kayys.wayang.rest;

import java.nio.file.Path;
import java.time.Clock;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path as JaxrsPath;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import io.smallrye.common.annotation.Blocking;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.audit.PlatformAuditStore;
import tech.kayys.wayang.store.jdbc.JdbcPlatformAuditStore;
import tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveLedgerInventory;

/** Platform-operator-only, audited, bounded and read-only release archive reconciliation. */
@JaxrsPath("/api/v1/platform/release-archives")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
@Blocking
public class PlatformArchiveReconciliationResource {

    @Inject PlatformOperatorAuthorizer authorizer;
    @Inject Principals principals;
    @Inject WayangBeans beans;
    @Inject ReleaseConfig releases;
    @Inject Clock clock;

    @POST
    @JaxrsPath("/reconcile")
    public PlatformArchiveReconciliationService.Report reconcile(
            @QueryParam("maxObjects") Integer maxObjects,
            @QueryParam("maxReferences") Integer maxReferences,
            @QueryParam("maxEntries") Integer maxEntries,
            @QueryParam("maxBytes") Long maxBytes) {
        Principal principal = principals.current();
        // This check must precede datasource, ledger and filesystem inventory construction/access.
        authorizer.require(principal);

        int objects = maxObjects == null ? 10_000 : maxObjects;
        int references = maxReferences == null ? 50_000 : maxReferences;
        int entries = maxEntries == null ? 100_000 : maxEntries;
        long bytes = maxBytes == null ? Math.min(releases.archiveMaxBytes, 268_435_456L) : maxBytes;
        final PlatformArchiveReconciliationService.Limits limits;
        try {
            limits = new PlatformArchiveReconciliationService.Limits(objects, references, entries, bytes);
        } catch (IllegalArgumentException invalid) {
            throw ApiException.badRequest(invalid.getMessage());
        }

        if (!"jdbc".equals(beans.storeKind)) {
            throw new ApiException(ApiException.Code.UNAVAILABLE,
                    "Platform archive reconciliation requires wayang.store=jdbc");
        }
        var dataSource = beans.jdbc();
        PlatformAuditStore audit = new JdbcPlatformAuditStore(dataSource);
        var service = new PlatformArchiveReconciliationService(audit, clock);
        return service.reconcile(principal.userId(), limits, () -> {
            var ledger = new JdbcReleaseArchiveLedgerInventory(dataSource).scan(
                    limits.maxObjects(), limits.maxReferences());
            var filesystem = new FileSystemReleaseArchiveInventory(Path.of(releases.archiveDirectory),
                    new FileSystemReleaseArchiveInventory.Limits(limits.maxEntries(), limits.maxBytes(),
                            limits.maxBytes())).scan();
            return ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        });
    }
}
