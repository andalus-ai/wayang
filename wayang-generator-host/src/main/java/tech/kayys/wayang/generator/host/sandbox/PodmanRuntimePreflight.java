package tech.kayys.wayang.generator.host.sandbox;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Fail-closed host prerequisite check for the planned rootless Podman backend.
 *
 * <p>This is deliberately only a preflight. It does not launch a container, verify
 * Podman's effective security configuration, or attest isolation. A successful
 * result must never be treated as permission to execute a provider.</p>
 */
public final class PodmanRuntimePreflight {
    public static final Path DEFAULT_CGROUP_ROOT = Path.of("/sys/fs/cgroup");
    public static final Path DEFAULT_PROC_SELF = Path.of("/proc/self");

    public record Readiness(Path executable, Path cgroupRoot, long hostUid) {
        public Readiness {
            Objects.requireNonNull(executable, "executable");
            Objects.requireNonNull(cgroupRoot, "cgroupRoot");
            if (hostUid <= 0) {
                throw new IllegalArgumentException("Rootless Podman requires a non-root host identity");
            }
        }
    }

    /**
     * Checks Linux, a non-root effective UID, cgroup v2 and an explicitly configured
     * Podman executable. No shell is invoked and no inherited environment is inspected.
     */
    public Readiness inspect(Path executable) throws IOException {
        return inspect(System.getProperty("os.name", ""), effectiveUid(), executable, DEFAULT_CGROUP_ROOT);
    }

    static Readiness inspect(String osName, long uid, Path executable, Path cgroupRoot) throws IOException {
        Objects.requireNonNull(osName, "osName");
        Objects.requireNonNull(executable, "executable");
        Objects.requireNonNull(cgroupRoot, "cgroupRoot");

        if (!osName.toLowerCase(java.util.Locale.ROOT).contains("linux")) {
            throw new IOException("The Podman generator backend is supported only on Linux");
        }
        if (uid <= 0) {
            throw new IOException("The Podman generator backend must run under a non-root host identity");
        }

        Path binary = executable.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(binary)
                || !Files.isRegularFile(binary, LinkOption.NOFOLLOW_LINKS)
                || !Files.isExecutable(binary)) {
            throw new IOException("Configured Podman executable must be a regular, executable, non-symlink file");
        }

        Path cgroups = cgroupRoot.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(cgroups)
                || !Files.isDirectory(cgroups, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(cgroups.resolve("cgroup.controllers"), LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(cgroups.resolve("cgroup.controllers"))) {
            throw new IOException("A non-symlink cgroup v2 hierarchy is required for resource enforcement");
        }

        return new Readiness(binary, cgroups, uid);
    }

    private static long effectiveUid() throws IOException {
        try {
            Object uid = Files.getAttribute(DEFAULT_PROC_SELF, "unix:uid", LinkOption.NOFOLLOW_LINKS);
            if (uid instanceof Number number) return number.longValue();
            throw new IOException("Unable to determine the current Linux UID");
        } catch (UnsupportedOperationException | IllegalArgumentException failure) {
            throw new IOException("Unable to determine the current Linux UID", failure);
        }
    }
}
