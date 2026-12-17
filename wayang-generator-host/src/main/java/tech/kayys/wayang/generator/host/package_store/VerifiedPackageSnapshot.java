package tech.kayys.wayang.generator.host.package_store;

import tech.kayys.wayang.generator.planner.verification.VerificationReceipt;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Private, read-only copy of one verified package. The backing path is intentionally
 * not exposed; callers hand the stream to a trusted sandbox adapter which must mount
 * or copy it read-only and recheck the digest at the execution boundary.
 */
public final class VerifiedPackageSnapshot implements AutoCloseable {
    private final VerificationReceipt receipt;
    private final Path snapshot;
    private final AtomicBoolean opened = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    VerifiedPackageSnapshot(VerificationReceipt receipt, Path snapshot) {
        this.receipt = receipt;
        this.snapshot = snapshot;
    }

    public VerificationReceipt receipt() {
        return receipt;
    }

    public long sizeBytes() {
        return receipt.sizeBytes();
    }

    /** Opens the snapshot once; the caller must close the returned stream. */
    public InputStream openStream() throws IOException {
        if (closed.get()) {
            throw new IOException("Package snapshot is closed");
        }
        if (!opened.compareAndSet(false, true)) {
            throw new IOException("Package snapshot stream has already been opened");
        }
        try {
            return Files.newInputStream(snapshot, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException e) {
            opened.set(false);
            throw e;
        }
    }

    @Override
    public void close() throws IOException {
        if (closed.compareAndSet(false, true)) {
            Files.deleteIfExists(snapshot);
        }
    }
}
