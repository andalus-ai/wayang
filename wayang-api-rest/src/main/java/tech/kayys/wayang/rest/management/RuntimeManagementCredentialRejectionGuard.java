package tech.kayys.wayang.rest.management;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Shared process-local circuit breaker for a rejected runtime registration credential.
 *
 * <p>The rejected value is a one-way SHA-256 fingerprint, never the bearer itself. A different
 * stored credential clears the rejection so an operator can rotate credentials without
 * restarting the runtime.</p>
 */
@ApplicationScoped
public class RuntimeManagementCredentialRejectionGuard {
    private String rejectedFingerprint;

    /**
     * Returns {@code true} when this credential has already been rejected. Observing a different
     * credential clears the previous rejection and permits the new credential to be tried.
     */
    public synchronized boolean isRejected(String registrationToken) {
        if (registrationToken == null || registrationToken.isBlank()) {
            return false;
        }

        String candidate = fingerprint(registrationToken);
        if (candidate.equals(rejectedFingerprint)) {
            return true;
        }
        rejectedFingerprint = null;
        return false;
    }

    /** Records a credential rejection without retaining the bearer token. */
    public synchronized void reject(String registrationToken) {
        if (registrationToken == null || registrationToken.isBlank()) {
            return;
        }
        rejectedFingerprint = fingerprint(registrationToken);
    }

    private static String fingerprint(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
