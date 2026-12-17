package tech.kayys.wayang.rest.management;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RuntimeManagementCredentialRejectionGuardTest {
    private final RuntimeManagementCredentialRejectionGuard guard =
            new RuntimeManagementCredentialRejectionGuard();

    @Test
    void rejectedCredentialIsSuppressedUntilCredentialChanges() {
        guard.reject("registration-token-a");

        assertTrue(guard.isRejected("registration-token-a"));
        assertFalse(guard.isRejected("registration-token-b"));
        assertFalse(guard.isRejected("registration-token-b"));
        assertTrue(guard.isRejected("registration-token-a"));
    }

    @Test
    void blankCredentialsAreNeverMarkedRejected() {
        guard.reject(null);
        guard.reject(" ");

        assertFalse(guard.isRejected(null));
        assertFalse(guard.isRejected(""));
        assertFalse(guard.isRejected(" "));
    }

    @Test
    void rejectionCanBeReplacedByAnotherRejectedCredential() {
        guard.reject("registration-token-a");
        assertFalse(guard.isRejected("registration-token-b"));

        guard.reject("registration-token-b");

        assertFalse(guard.isRejected("registration-token-a"));
        assertTrue(guard.isRejected("registration-token-b"));
    }
}
