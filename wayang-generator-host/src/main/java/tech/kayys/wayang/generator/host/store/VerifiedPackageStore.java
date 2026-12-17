package tech.kayys.wayang.generator.host.store;

import tech.kayys.wayang.generator.planner.verification.VerificationReceipt;

import java.io.IOException;
import java.io.InputStream;

/**
 * Host-owned storage for package bytes whose digest and provenance were already verified.
 *
 * Implementations must independently recheck the locked digest and byte count. A receipt
 * is evidence supplied by the trusted host pipeline, not a cryptographic credential.
 */
public interface VerifiedPackageStore {
    /**
     * Copies, bounds and hashes {@code content}; does not close the caller-owned stream.
     * The operation publishes bytes only after digest and size match the receipt. If the
     * exact digest is already stored, it revalidates that object and returns without
     * consuming the supplied stream.
     */
    void store(VerificationReceipt receipt, InputStream content) throws IOException;

    /**
     * Creates a private, read-only snapshot and rechecks its bytes before returning it.
     * The returned snapshot owns temporary resources and must be closed.
     */
    VerifiedPackageSnapshot openSnapshot(VerificationReceipt receipt) throws IOException;
}
