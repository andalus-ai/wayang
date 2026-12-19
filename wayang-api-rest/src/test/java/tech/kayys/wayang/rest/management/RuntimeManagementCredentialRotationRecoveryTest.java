package tech.kayys.wayang.rest.management;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the local host-side half of Console credential rotation: replacing
 * the persisted bearer is observed by the shared rejection guard without
 * restarting or reconstructing either component.
 */
class RuntimeManagementCredentialRotationRecoveryTest {
    @TempDir Path directory;

    @Test
    void installingRotatedCredentialReopensManagementOperations() throws Exception {
        FileManagementCredentialStore store = new FileManagementCredentialStore();
        Field path = FileManagementCredentialStore.class.getDeclaredField("configuredPath");
        path.setAccessible(true);
        path.set(store, Optional.of(directory.resolve("registration-token").toString()));

        RuntimeManagementCredentialRejectionGuard guard = new RuntimeManagementCredentialRejectionGuard();
        String rejectedBearer = "old-registration-bearer";
        String rotatedBearer = "new-registration-bearer";

        store.save(rejectedBearer);
        guard.reject(store.load().orElseThrow());

        assertTrue(guard.isRejected(store.load().orElseThrow()),
                "the rejected credential must remain suppressed across scheduled operations");

        store.save(rotatedBearer);

        String reloadedBearer = store.load().orElseThrow();
        assertEquals(rotatedBearer, reloadedBearer);
        assertFalse(guard.isRejected(reloadedBearer),
                "the first operation observing the replacement credential must clear suppression");
        assertFalse(guard.isRejected(store.load().orElseThrow()),
                "subsequent operations must be allowed to use the replacement credential");
    }

    @Test
    void rejectionGuardStoresOnlyCredentialFingerprint() throws Exception {
        RuntimeManagementCredentialRejectionGuard guard = new RuntimeManagementCredentialRejectionGuard();
        String bearer = "sensitive-registration-bearer";
        guard.reject(bearer);

        Field fingerprint = RuntimeManagementCredentialRejectionGuard.class
                .getDeclaredField("rejectedFingerprint");
        fingerprint.setAccessible(true);
        String stored = (String) fingerprint.get(guard);

        assertNotNull(stored);
        assertNotEquals(bearer, stored);
        assertTrue(stored.matches("[0-9a-f]{64}"));
    }
}
