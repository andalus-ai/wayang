package tech.kayys.wayang.generator.host.sandbox;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;

/**
 * One isolated attempt. stdin/stdout are the framed protocol channel; stderr is a
 * separately bounded diagnostic channel enforced by the adapter, not by callers.
 */
public interface SandboxSession extends AutoCloseable {
    IsolationAttestation attestation();

    OutputStream protocolInput() throws IOException;

    InputStream protocolOutput() throws IOException;

    InputStream diagnosticOutput() throws IOException;

    /** Requests graceful termination; implementations must not treat interruption as termination. */
    void requestTermination() throws IOException;

    /** Waits at most the supplied duration, returning empty while the sandbox is still alive. */
    java.util.Optional<SandboxExit> awaitTermination(Duration timeout) throws IOException, InterruptedException;

    /** Must terminate the complete sandbox process/container/cgroup before returning. */
    void kill() throws IOException;

    @Override
    void close() throws IOException;
}
