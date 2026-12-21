package tech.kayys.wayang.generator.host.sandbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Executes a bounded, shell-free Podman inspect command.
 *
 * <p>The returned bytes are untrusted input. This class deliberately does not
 * translate inspect JSON into runtime evidence; a strict parser and independent
 * cgroup/security inspectors must do that before the evidence verifier is called.</p>
 */
public final class PodmanInspectClient {
    private static final int MAX_STDOUT_LIMIT = 4 * 1024 * 1024;
    private static final int MAX_STDERR_LIMIT = 64 * 1024;
    private static final Duration MAX_TIMEOUT = Duration.ofSeconds(60);
    private static final List<String> ENVIRONMENT_KEYS = List.of("HOME", "XDG_RUNTIME_DIR", "TMPDIR");

    public record Configuration(
            Path executable,
            Map<String, String> environment,
            Duration timeout,
            int maxStdoutBytes,
            int maxStderrBytes) {
        public Configuration {
            Objects.requireNonNull(executable, "executable");
            Objects.requireNonNull(environment, "environment");
            Objects.requireNonNull(timeout, "timeout");
            executable = executable.toAbsolutePath().normalize();
            if (Files.isSymbolicLink(executable)
                    || !Files.isRegularFile(executable, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isExecutable(executable)) {
                throw new IllegalArgumentException("Podman executable must be a regular executable non-symlink file");
            }
            if (timeout.isZero() || timeout.isNegative() || timeout.compareTo(MAX_TIMEOUT) > 0
                    || maxStdoutBytes <= 0 || maxStdoutBytes > MAX_STDOUT_LIMIT
                    || maxStderrBytes <= 0 || maxStderrBytes > MAX_STDERR_LIMIT) {
                throw new IllegalArgumentException("Podman inspection timeout or output bounds are invalid");
            }
            for (var entry : environment.entrySet()) {
                if (!ENVIRONMENT_KEYS.contains(entry.getKey())
                        || entry.getValue() == null
                        || entry.getValue().isBlank()
                        || entry.getValue().indexOf('\0') >= 0
                        || entry.getValue().indexOf('\n') >= 0
                        || entry.getValue().indexOf('\r') >= 0) {
                    throw new IllegalArgumentException("Podman inspection environment contains an unsupported value");
                }
                Path value = Path.of(entry.getValue());
                if (!value.isAbsolute()) {
                    throw new IllegalArgumentException("Podman inspection environment paths must be absolute");
                }
            }
            environment = Map.copyOf(environment);
        }
    }

    /** Defensive, bounded result. Stderr is intentionally never exposed to callers. */
    public record InspectionOutput(String containerId, byte[] json, int exitCode) {
        public InspectionOutput {
            Objects.requireNonNull(containerId, "containerId");
            Objects.requireNonNull(json, "json");
            if (exitCode != 0 || json.length == 0) {
                throw new IllegalArgumentException("A successful non-empty inspect result is required");
            }
            json = json.clone();
        }

        @Override
        public byte[] json() {
            return json.clone();
        }

        public String jsonUtf8() {
            return new String(json, StandardCharsets.UTF_8);
        }
    }

    public InspectionOutput inspect(Configuration configuration, String containerId) throws IOException {
        Objects.requireNonNull(configuration, "configuration");
        validateContainerId(containerId);

        List<String> command = List.of(
                configuration.executable().toString(),
                "--log-level=error",
                "inspect",
                "--format=json",
                containerId);
        ProcessBuilder builder = new ProcessBuilder(command);
        Map<String, String> environment = builder.environment();
        environment.clear();
        environment.putAll(configuration.environment());

        Process process = builder.start();
        AtomicReference<Captured> stdout = new AtomicReference<>();
        AtomicReference<Captured> stderr = new AtomicReference<>();
        AtomicReference<IOException> streamFailure = new AtomicReference<>();

        Thread stdoutPump = Thread.ofVirtual().name("wayang-podman-inspect-stdout").start(() -> {
            try {
                stdout.set(capture(process.getInputStream(), configuration.maxStdoutBytes()));
            } catch (IOException failure) {
                streamFailure.compareAndSet(null, failure);
            }
        });
        Thread stderrPump = Thread.ofVirtual().name("wayang-podman-inspect-stderr").start(() -> {
            try {
                // Drain stderr to avoid pipe deadlock, but retain no diagnostic content.
                capture(process.getErrorStream(), configuration.maxStderrBytes());
            } catch (IOException failure) {
                streamFailure.compareAndSet(null, failure);
            }
        });

        try {
            if (!process.waitFor(configuration.timeout().toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                terminateTree(process);
                joinPumps(stdoutPump, stderrPump);
                throw new IOException("Podman inspect exceeded its execution deadline");
            }
            joinPumps(stdoutPump, stderrPump);
            IOException pumpFailure = streamFailure.get();
            if (pumpFailure != null) {
                throw new IOException("Unable to safely collect bounded Podman inspect output", pumpFailure);
            }
            Captured captured = stdout.get();
            if (captured == null || captured.exceeded()) {
                throw new IOException("Podman inspect output exceeded the configured byte limit");
            }
            if (process.exitValue() != 0) {
                throw new IOException("Podman inspect failed with exit code " + process.exitValue());
            }
            if (captured.bytes().length == 0) {
                throw new IOException("Podman inspect returned an empty result");
            }
            return new InspectionOutput(containerId, captured.bytes(), process.exitValue());
        } catch (InterruptedException interrupted) {
            terminateTree(process);
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for Podman inspect", interrupted);
        } finally {
            if (process.isAlive()) {
                terminateTree(process);
            }
            closeQuietly(process.getInputStream());
            closeQuietly(process.getErrorStream());
            closeQuietly(process.getOutputStream());
        }
    }

    static List<String> command(Configuration configuration, String containerId) {
        Objects.requireNonNull(configuration, "configuration");
        validateContainerId(containerId);
        return List.of(configuration.executable().toString(), "--log-level=error",
                "inspect", "--format=json", containerId);
    }

    private static void validateContainerId(String containerId) {
        if (containerId == null || !containerId.matches("[a-fA-F0-9]{12,64}")) {
            throw new IllegalArgumentException("Podman inspection requires a full hexadecimal container ID");
        }
    }

    private record Captured(byte[] bytes, boolean exceeded) {}

    private static Captured capture(InputStream input, int maximumBytes) throws IOException {
        try (input; ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(maximumBytes, 8192))) {
            byte[] buffer = new byte[8192];
            boolean exceeded = false;
            int read;
            while ((read = input.read(buffer)) != -1) {
                int remaining = maximumBytes - output.size();
                if (remaining > 0) {
                    output.write(buffer, 0, Math.min(read, remaining));
                }
                if (read > remaining) exceeded = true;
            }
            return new Captured(output.toByteArray(), exceeded);
        }
    }

    private static void joinPumps(Thread stdout, Thread stderr) throws InterruptedException, IOException {
        stdout.join(2_000);
        stderr.join(2_000);
        if (stdout.isAlive() || stderr.isAlive()) {
            throw new IOException("Podman inspect output streams did not terminate");
        }
    }

    private static void terminateTree(Process process) {
        process.toHandle().descendants().forEach(handle -> {
            if (handle.isAlive()) handle.destroyForcibly();
        });
        if (process.isAlive()) process.destroyForcibly();
        try {
            process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void closeQuietly(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception ignored) {
            // Cleanup is best-effort here; process termination remains authoritative.
        }
    }
}
