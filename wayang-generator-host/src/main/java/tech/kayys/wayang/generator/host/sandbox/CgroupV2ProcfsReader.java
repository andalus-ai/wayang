package tech.kayys.wayang.generator.host.sandbox;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.Set;

/**
 * Obtains a bounded, handle-relative snapshot of one host process's procfs
 * identity and cgroup metadata.
 *
 * <p>The process start-time field is sampled before and after the metadata
 * reads. A changed value means the PID was reused (or the process changed),
 * and the snapshot is rejected. All reads are relative to an opened /proc
 * directory and use NOFOLLOW_LINKS; unsupported filesystem providers fail
 * closed rather than falling back to ordinary path reads.</p>
 *
 * <p>This is an identity-stability primitive, not proof that the PID belongs
 * to a particular Podman container. Callers must bind the PID to the runtime
 * inspection result and verify the cgroup/container relationship separately.</p>
 */
public final class CgroupV2ProcfsReader {
    private static final int MAX_STAT_BYTES = 16 * 1024;
    private static final int MAX_CGROUP_BYTES = 64 * 1024;
    private static final int MAX_MOUNTINFO_BYTES = 1024 * 1024;
    private static final Set<java.nio.file.OpenOption> READ_NOFOLLOW =
            Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);

    public record ProcessSnapshot(long pid, long startTimeTicks, String cgroup, String mountInfo) {
        public ProcessSnapshot {
            if (pid <= 0 || startTimeTicks <= 0) {
                throw new IllegalArgumentException("Process identity must contain positive PID and start time");
            }
            Objects.requireNonNull(cgroup, "cgroup");
            Objects.requireNonNull(mountInfo, "mountInfo");
            if (cgroup.isEmpty() || mountInfo.isEmpty()) {
                throw new IllegalArgumentException("Procfs metadata must not be empty");
            }
        }
    }

    /**
     * Reads /proc/{pid}/stat, cgroup and mountinfo from one opened process
     * directory and rejects a PID whose start time changes during collection.
     */
    public ProcessSnapshot read(long pid) throws IOException {
        if (pid <= 0) {
            throw new IllegalArgumentException("PID must be positive");
        }

        try (SecureDirectoryStream<Path> proc = openSecureDirectory(Path.of("/proc"))) {
            try (SecureDirectoryStream<Path> process = proc.newDirectoryStream(
                    Path.of(Long.toString(pid)), LinkOption.NOFOLLOW_LINKS)) {
                String before = readText(process, "stat", MAX_STAT_BYTES, StandardCharsets.ISO_8859_1);
                String cgroup = readText(process, "cgroup", MAX_CGROUP_BYTES, StandardCharsets.US_ASCII);
                String mountInfo = readText(process, "mountinfo", MAX_MOUNTINFO_BYTES, StandardCharsets.US_ASCII);
                String after = readText(process, "stat", MAX_STAT_BYTES, StandardCharsets.ISO_8859_1);

                long beforeStart = parseStartTimeTicks(before);
                long afterStart = parseStartTimeTicks(after);
                if (beforeStart != afterStart) {
                    throw new IOException("Process identity changed while collecting procfs metadata");
                }
                return new ProcessSnapshot(pid, beforeStart, cgroup, mountInfo);
            }
        }
    }

    static long parseStartTimeTicks(String stat) {
        Objects.requireNonNull(stat, "stat");
        // comm is parenthesized and may itself contain spaces or ')' characters.
        int closingParen = stat.lastIndexOf(')');
        if (closingParen < 0 || closingParen + 1 >= stat.length()) {
            throw new IllegalArgumentException("Malformed /proc/<pid>/stat record");
        }
        String[] fields = stat.substring(closingParen + 1).trim().split("\\s+");
        // The first token is field 3 (state); starttime is field 22 (index 19).
        if (fields.length <= 19 || fields[0].length() != 1) {
            throw new IllegalArgumentException("Incomplete /proc/<pid>/stat record");
        }
        String startTime = fields[19];
        if (!startTime.matches("[0-9]+")) {
            throw new IllegalArgumentException("Process start time must be an unsigned decimal integer");
        }
        try {
            long parsed = Long.parseLong(startTime);
            if (parsed <= 0) throw new IllegalArgumentException("Process start time must be positive");
            return parsed;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("Process start time exceeds the supported range", failure);
        }
    }

    private static SecureDirectoryStream<Path> openSecureDirectory(Path path) throws IOException {
        DirectoryStream<Path> stream = Files.newDirectoryStream(path);
        if (!(stream instanceof SecureDirectoryStream<?> secure)) {
            stream.close();
            throw new IllegalStateException("Filesystem provider does not support secure procfs directory operations");
        }
        @SuppressWarnings("unchecked")
        SecureDirectoryStream<Path> typed = (SecureDirectoryStream<Path>) secure;
        return typed;
    }

    private static String readText(
            SecureDirectoryStream<Path> directory,
            String name,
            int maximumBytes,
            java.nio.charset.Charset charset) throws IOException {
        try (SeekableByteChannel channel = directory.newByteChannel(Path.of(name), READ_NOFOLLOW)) {
            ByteBuffer buffer = ByteBuffer.allocate(maximumBytes + 1);
            while (buffer.hasRemaining()) {
                int count = channel.read(buffer);
                if (count < 0) break;
                if (count == 0) throw new IOException("Procfs read made no progress");
            }
            if (buffer.position() > maximumBytes) {
                throw new IOException("Procfs " + name + " exceeds its byte limit");
            }
            buffer.flip();
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            if (charset.equals(StandardCharsets.US_ASCII)) {
                for (byte value : bytes) {
                    if ((value & 0x80) != 0 || value == 0) {
                        throw new IOException("Procfs " + name + " contains non-ASCII or NUL bytes");
                    }
                }
            }
            String value = new String(bytes, charset);
            if (value.isEmpty()) throw new IOException("Procfs " + name + " is empty");
            return value;
        }
    }
}
