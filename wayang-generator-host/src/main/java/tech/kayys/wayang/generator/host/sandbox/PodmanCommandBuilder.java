package tech.kayys.wayang.generator.host.sandbox;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Deterministic, shell-free Podman argument construction.
 *
 * <p>This class does not execute Podman and does not attest that the resulting
 * options were applied. Its mount inputs must be resolved by trusted host code.</p>
 */
public final class PodmanCommandBuilder {
    public static final String WORKER_IMAGE_PATH = "/opt/wayang/worker";
    public static final String STAGING_CONTAINER_PATH = "/work/staging";

    public record PackageMount(String sha256, Path hostPath) {
        public PackageMount {
            Objects.requireNonNull(sha256, "sha256");
            Objects.requireNonNull(hostPath, "hostPath");
            if (!sha256.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Package mount requires a SHA-256 digest");
            }
            hostPath = validateHostPath(hostPath, "package");
        }
    }

    /**
     * A staging mount is accepted only when a trusted host quota adapter has
     * already provisioned and verified the bounded filesystem/volume.
     */
    public record StagingMount(Path hostPath, long enforcedBytes, boolean quotaEnforced) {
        public StagingMount {
            Objects.requireNonNull(hostPath, "hostPath");
            hostPath = validateHostPath(hostPath, "staging");
            if (enforcedBytes <= 0 || !quotaEnforced) {
                throw new IllegalArgumentException("Staging mount must have an enforced positive storage quota");
            }
        }
    }

    public record Configuration(
            Path podmanExecutable,
            String workerImage,
            Path seccompProfile,
            String seccompProfileSha256,
            int workerUid,
            int workerGid,
            List<String> workerArguments) {
        public Configuration {
            Objects.requireNonNull(podmanExecutable, "podmanExecutable");
            Objects.requireNonNull(workerImage, "workerImage");
            Objects.requireNonNull(seccompProfile, "seccompProfile");
            Objects.requireNonNull(seccompProfileSha256, "seccompProfileSha256");
            Objects.requireNonNull(workerArguments, "workerArguments");
            podmanExecutable = validateExecutable(podmanExecutable);
            seccompProfile = validateRegularFile(seccompProfile, "seccomp profile");
            if (!fileSha256(seccompProfile).equals(seccompProfileSha256)) {
                throw new IllegalArgumentException("Seccomp profile bytes do not match the configured SHA-256 digest");
            }
            if (!workerImage.matches("[a-zA-Z0-9._/:-]+@sha256:[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Worker image must be pinned by an immutable SHA-256 digest");
            }
            if (!seccompProfileSha256.matches("[a-f0-9]{64}") || workerUid <= 0 || workerGid <= 0) {
                throw new IllegalArgumentException("Invalid seccomp digest or non-root worker identity");
            }
            workerArguments = List.copyOf(workerArguments);
            if (workerArguments.stream().anyMatch(value -> value == null || value.indexOf('\0') >= 0)) {
                throw new IllegalArgumentException("Worker arguments must be non-null and contain no NUL characters");
            }
        }
    }

    public List<String> build(Configuration configuration, SandboxLaunchRequest request,
            List<PackageMount> packages, StagingMount staging) {
        Objects.requireNonNull(configuration, "configuration");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(packages, "packages");
        Objects.requireNonNull(staging, "staging");
        packages = List.copyOf(packages);
        if (packages.size() != request.verifiedPackageSha256().size()) {
            throw new IllegalArgumentException("Package mounts must match the request's verified package set");
        }
        if (staging.enforcedBytes() > request.policy().maxWritableBytes()) {
            throw new IllegalArgumentException("Staging quota exceeds the requested writable-storage ceiling");
        }
        HashSet<String> seen = new HashSet<>();
        for (int i = 0; i < packages.size(); i++) {
            PackageMount mount = packages.get(i);
            if (!mount.sha256().equals(request.verifiedPackageSha256().get(i))
                    || !seen.add(mount.hostPath().toString())) {
                throw new IllegalArgumentException("Package mounts must match the exact ordered verified digest list");
            }
        }
        if (seen.contains(staging.hostPath().toString())) {
            throw new IllegalArgumentException("Staging and package mounts must be distinct");
        }

        List<String> args = new ArrayList<>();
        args.add(configuration.podmanExecutable().toString());
        args.add("run");
        args.add("--rm");
        args.add("--interactive");
        args.add("--name");
        args.add("wayang-generator-" + request.attemptId());
        args.add("--network=none");
        args.add("--read-only");
        args.add("--cap-drop=all");
        args.add("--security-opt=no-new-privileges");
        args.add("--security-opt=seccomp=" + configuration.seccompProfile());
        args.add("--user=" + configuration.workerUid() + ":" + configuration.workerGid());
        args.add("--memory=" + request.policy().maxMemoryBytes());
        args.add("--pids-limit=" + request.policy().maxProcesses());
        args.add("--ulimit=nofile=" + request.policy().maxOpenFiles());
        for (int i = 0; i < packages.size(); i++) {
            args.add("--mount");
            args.add("type=bind,src=" + packages.get(i).hostPath()
                    + ",dst=" + WORKER_IMAGE_PATH + "/packages/" + i + ",ro=true");
        }
        args.add("--mount");
        args.add("type=bind,src=" + staging.hostPath() + ",dst=" + STAGING_CONTAINER_PATH + ",rw=true");
        args.add(configuration.workerImage());
        args.add("/usr/local/bin/wayang-generator-worker");
        args.add("--attempt-id");
        args.add(request.attemptId().toString());
        args.add("--protocol-version");
        args.add(Integer.toString(request.protocolVersion()));
        args.addAll(configuration.workerArguments());
        return List.copyOf(args);
    }

    private static Path validateHostPath(Path path, String label) {
        Path normalized = path.toAbsolutePath().normalize();
        if (!normalized.isAbsolute() || normalized.toString().contains(",")
                || Files.isSymbolicLink(normalized) || !Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(label + " mount must be an existing non-symlink directory without mount-option delimiters");
        }
        return normalized;
    }

    private static Path validateExecutable(Path path) {
        Path normalized = path.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(normalized) || !Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)
                || !Files.isExecutable(normalized)) {
            throw new IllegalArgumentException("Podman executable must be a regular executable non-symlink file");
        }
        return normalized;
    }

    private static String fileSha256(Path path) {
        try (var input = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalArgumentException("Unable to verify " + path.getFileName() + " digest", failure);
        }
    }

    private static Path validateRegularFile(Path path, String label) {
        Path normalized = path.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(normalized) || !Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)
                || !Files.isReadable(normalized)) {
            throw new IllegalArgumentException(label + " must be a readable regular non-symlink file");
        }
        return normalized;
    }
}
