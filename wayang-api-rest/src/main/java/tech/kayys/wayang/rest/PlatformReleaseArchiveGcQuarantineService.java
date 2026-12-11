package tech.kayys.wayang.rest;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import javax.sql.DataSource;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;
import tech.kayys.wayang.api.project.ReleaseArchiveStore;
import tech.kayys.wayang.store.jdbc.FilesystemReleaseArchiveQuarantineStore;
import tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveQuarantineCoordinator;

/**
 * Audited, single-object quarantine orchestration. The caller supplies no filesystem path:
 * the active object path is derived from the validated content digest and the known archive layout.
 */
public final class PlatformReleaseArchiveGcQuarantineService {
    @FunctionalInterface
    interface QuarantineAction {
        JdbcReleaseArchiveQuarantineCoordinator.Outcome quarantine(String digest, UUID token, java.time.Instant at);
    }

    private final PlatformReleaseArchiveGcAuditService audit;
    private final Clock clock;
    private final QuarantineAction action;

    public PlatformReleaseArchiveGcQuarantineService(DataSource dataSource, PlatformAuditStore auditStore,
            Path activeRoot, Path quarantineRoot, Clock clock) {
        Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(auditStore, "auditStore");
        this.clock = Objects.requireNonNull(clock, "clock");
        var coordinator = new JdbcReleaseArchiveQuarantineCoordinator(dataSource);
        var storage = new FilesystemReleaseArchiveQuarantineStore(activeRoot, quarantineRoot);
        this.audit = new PlatformReleaseArchiveGcAuditService(auditStore, clock);
        this.action = (digest, token, at) -> coordinator.quarantine(digest, token, at,
                verifiedDigest -> storage.quarantine(relativeObjectPath(verifiedDigest), verifiedDigest));
    }

    PlatformReleaseArchiveGcQuarantineService(PlatformReleaseArchiveGcAuditService audit, Clock clock,
            QuarantineAction action) {
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.action = Objects.requireNonNull(action, "action");
    }

    public JdbcReleaseArchiveQuarantineCoordinator.Outcome quarantine(String actorSubject,
            String archiveSha256, UUID claimToken) {
        String digest = ReleaseArchiveStore.normalizeDigest(archiveSha256);
        Objects.requireNonNull(claimToken, "claimToken");
        return audit.execute(actorSubject, PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_QUARANTINE,
                new PlatformReleaseArchiveGcAuditService.Bounds(1), () -> {
                    var outcome = action.quarantine(digest, claimToken, clock.instant());
                    String classification = switch (outcome) {
                        case QUARANTINED -> "QUARANTINED";
                        case NOT_ELIGIBLE -> "NOT_ELIGIBLE";
                        case STALE_CLAIM -> "STALE_CLAIM";
                    };
                    return new PlatformReleaseArchiveGcAuditService.Result<>(outcome,
                            Map.of(classification, 1L), true);
                });
    }

    static Path relativeObjectPath(String digest) {
        String normalized = ReleaseArchiveStore.normalizeDigest(digest);
        return Path.of(normalized.substring(0, 2), normalized.substring(2, 4), normalized + ".zip");
    }
}
