package tech.kayys.wayang.generator.host.protocol;

import tech.kayys.wayang.generator.spi.OutputReceipt;
import tech.kayys.wayang.generator.spi.OutputSink;
import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

/**
 * Receives one output at a time under explicit per-file and aggregate memory bounds.
 * The worker never supplies a digest or receipt: the trusted OutputSink computes the
 * receipt from persisted bytes when the complete transfer is committed.
 *
 * <p>This implementation intentionally buffers only up to configured ceilings. A
 * future disk-spooled receiver may replace it without changing the protocol contract.</p>
 */
public final class BoundedOutputTransferReceiver {
    public record Limits(long maxOutputBytes, long maxTotalBytes, int maxChunks) {
        public Limits {
            if (maxOutputBytes <= 0 || maxTotalBytes <= 0 || maxOutputBytes > maxTotalBytes
                    || maxChunks <= 0) {
                throw new IllegalArgumentException("Invalid output transfer limits");
            }
        }
    }

    private final OutputSink sink;
    private final Limits limits;
    private UUID activeId;
    private PlannedOutput activeOutput;
    private ByteArrayOutputStream buffer;
    private long totalBytes;
    private int totalChunks;
    private boolean closed;

    public BoundedOutputTransferReceiver(OutputSink sink, Limits limits) {
        this.sink = Objects.requireNonNull(sink, "sink");
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    public synchronized void begin(UUID transferId, PlannedOutput output) {
        ensureOpen();
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(output, "output");
        if (activeId != null) throw new IllegalStateException("An output transfer is already active");
        activeId = transferId;
        activeOutput = output;
        buffer = new ByteArrayOutputStream();
    }

    public synchronized void acceptChunk(UUID transferId, byte[] chunk) throws IOException {
        ensureOpen();
        requireTransfer(transferId);
        Objects.requireNonNull(chunk, "chunk");
        if (chunk.length == 0) throw new IOException("Empty output chunks are not permitted");
        if (totalChunks >= limits.maxChunks()) throw abort("Output chunk count limit exceeded");
        long current = buffer.size();
        if (current > limits.maxOutputBytes() - chunk.length
                || totalBytes > limits.maxTotalBytes() - current - chunk.length) {
            throw abort("Output transfer byte limit exceeded");
        }
        buffer.write(chunk, 0, chunk.length);
        totalChunks++;
    }

    public synchronized OutputReceipt end(UUID transferId) throws IOException {
        ensureOpen();
        requireTransfer(transferId);
        byte[] bytes = buffer.toByteArray();
        try {
            OutputReceipt receipt = sink.write(activeOutput, new ByteArrayInputStream(bytes));
            if (receipt == null
                    || !receipt.relativePath().equals(activeOutput.relativePath())
                    || !receipt.artifactKind().equals(activeOutput.artifactKind())
                    || receipt.sizeBytes() != bytes.length) {
                throw new IOException("Host output sink returned a receipt inconsistent with the transfer");
            }
            totalBytes += bytes.length;
            return receipt;
        } finally {
            clearActive();
        }
    }

    public synchronized long receivedBytes() {
        return totalBytes + (buffer == null ? 0 : buffer.size());
    }

    public synchronized int receivedChunks() {
        return totalChunks;
    }

    public synchronized void close() {
        closed = true;
        clearActive();
    }

    private void requireTransfer(UUID id) {
        if (activeId == null || !activeId.equals(id)) {
            throw new IllegalStateException("Output frame does not match the active transfer");
        }
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Output receiver is closed");
    }

    private IOException abort(String message) {
        clearActive();
        return new IOException(message);
    }

    private void clearActive() {
        buffer = null;
        activeId = null;
        activeOutput = null;
    }
}
