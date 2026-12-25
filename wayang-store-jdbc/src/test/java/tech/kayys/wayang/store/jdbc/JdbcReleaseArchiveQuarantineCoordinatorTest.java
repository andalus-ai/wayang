package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** PostgreSQL-backed final-check and crash-recovery tests; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcReleaseArchiveQuarantineCoordinatorTest {
    private static final Instant NOW = Instant.parse("2026-12-10T00:00:00Z");

    @TempDir
    Path temporary;

    private static JdbcWaitRegistryIT.DriverManagerDataSource dataSource() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        return url == null || url.isBlank() ? null : new JdbcWaitRegistryIT.DriverManagerDataSource(url);
    }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private JdbcReleaseArchiveGcStore.Claim claim(JdbcWaitRegistryIT.DriverManagerDataSource dataSource,
            String digest) throws Exception {
        JdbcSchema.apply(dataSource);
        try (var connection = dataSource.getConnection();
                var insert = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_object (archive_sha256, created_ms)
                        VALUES (?, ?) ON CONFLICT (archive_sha256) DO NOTHING
                        """)) {
            insert.setString(1, digest);
            insert.setLong(2, Instant.parse("2025-01-01T00:00:00Z").toEpochMilli());
            insert.executeUpdate();
        }
        return new JdbcReleaseArchiveGcStore(dataSource)
                .claim(digest, Instant.parse("2026-01-01T00:00:00Z"), "quarantine-test", NOW).orElseThrow();
    }

    private Path activeObject(Path activeRoot, String digest, byte[] bytes) throws Exception {
        Path object = activeRoot.resolve(digest.substring(0, 2)).resolve(digest.substring(2, 4))
                .resolve(digest + ".zip");
        Files.createDirectories(object.getParent());
        Files.write(object, bytes);
        return object;
    }

    @Test
    void finalReferenceCheckBlocksQuarantineAfterAReferenceAppears() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        byte[] bytes = "release archive".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String digest = digest(bytes);
        var claim = claim(dataSource, digest);
        Path activeRoot = temporary.resolve("active");
        Path quarantineRoot = temporary.resolve("quarantine");
        Path active = activeObject(activeRoot, digest, bytes);
        var storage = new FilesystemReleaseArchiveQuarantineStore(activeRoot, quarantineRoot);
        try (var connection = dataSource.getConnection();
                var reference = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_reference
                            (owner_type, owner_id, archive_sha256, created_ms)
                        VALUES ('race-test', ?, ?, ?)
                        """)) {
            reference.setString(1, UUID.randomUUID().toString());
            reference.setString(2, digest);
            reference.setLong(3, NOW.toEpochMilli());
            reference.executeUpdate();
        }

        var coordinator = new JdbcReleaseArchiveQuarantineCoordinator(dataSource);
        var outcome = coordinator.quarantine(digest, claim.token(), NOW,
                value -> storage.quarantine(Path.of(value.substring(0, 2), value.substring(2, 4), value + ".zip"), value));

        assertEquals(JdbcReleaseArchiveQuarantineCoordinator.Outcome.NOT_ELIGIBLE, outcome);
        assertTrue(Files.exists(active));
        assertFalse(Files.exists(quarantineRoot.resolve(digest.substring(0, 2)).resolve(digest)));
    }

    @Test
    void retryRecoversCrashAfterNoReplaceMoveBeforeDatabaseCommit() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        byte[] bytes = "crash recovery archive".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String digest = digest(bytes);
        var claim = claim(dataSource, digest);
        Path activeRoot = temporary.resolve("active");
        Path quarantineRoot = temporary.resolve("quarantine");
        Path active = activeObject(activeRoot, digest, bytes);
        var storage = new FilesystemReleaseArchiveQuarantineStore(activeRoot, quarantineRoot);
        var coordinator = new JdbcReleaseArchiveQuarantineCoordinator(dataSource);
        var relative = Path.of(digest.substring(0, 2), digest.substring(2, 4), digest + ".zip");

        assertThrows(IllegalStateException.class, () -> coordinator.quarantine(digest, claim.token(), NOW, value -> {
            storage.quarantine(relative, value);
            throw new IllegalStateException("simulated process failure after filesystem move");
        }));
        assertFalse(Files.exists(active));
        assertTrue(Files.exists(quarantineRoot.resolve(digest.substring(0, 2)).resolve(digest)));

        var recovered = coordinator.quarantine(digest, claim.token(), NOW,
                value -> storage.quarantine(relative, value));
        assertEquals(JdbcReleaseArchiveQuarantineCoordinator.Outcome.QUARANTINED, recovered);
        var persisted = new JdbcReleaseArchiveGcStore(dataSource).listClaims(100).stream()
                .filter(item -> item.archiveSha256().equals(digest)).findFirst().orElseThrow();
        assertEquals(JdbcReleaseArchiveGcStore.State.QUARANTINED, persisted.state());
    }

    @Test
    void staleClaimCannotInvokeStorageMutation() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        byte[] bytes = "stale token archive".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String digest = digest(bytes);
        claim(dataSource, digest);
        var coordinator = new JdbcReleaseArchiveQuarantineCoordinator(dataSource);
        var outcome = coordinator.quarantine(digest, UUID.randomUUID(), NOW,
                value -> fail("stale claim must not invoke storage"));
        assertEquals(JdbcReleaseArchiveQuarantineCoordinator.Outcome.STALE_CLAIM, outcome);
    }
}
