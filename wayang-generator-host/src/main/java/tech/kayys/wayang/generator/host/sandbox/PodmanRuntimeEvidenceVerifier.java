package tech.kayys.wayang.generator.host.sandbox;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Validates a trusted adapter's post-launch runtime observation before it can
 * become an IsolationAttestation. This class does not inspect Podman itself.
 */
public final class PodmanRuntimeEvidenceVerifier {

    public record MountObservation(Path source, String destination, boolean readOnly) {
        public MountObservation {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(destination, "destination");
            source = source.toAbsolutePath().normalize();
            if (!destination.startsWith("/") || destination.contains("..") || destination.isBlank()) {
                throw new IllegalArgumentException("Container mount destination must be an absolute normalized path");
            }
        }
    }

    /**
     * Immutable normalized facts extracted by the trusted runtime inspector.
     * The inspector, not the provider worker, owns the provenance of these facts.
     */
    public record RuntimeObservation(
            String containerId,
            String imageSha256,
            boolean running,
            boolean rootless,
            boolean privileged,
            boolean hostNamespaces,
            boolean hostCredentialsExposed,
            String networkMode,
            boolean readOnlyRootFilesystem,
            boolean noNewPrivileges,
            boolean allCapabilitiesDropped,
            String seccompProfileSha256,
            long cpuMillis,
            long memoryBytes,
            int processLimit,
            int openFileLimit,
            long writableBytes,
            List<MountObservation> mounts) {
        public RuntimeObservation {
            Objects.requireNonNull(containerId, "containerId");
            Objects.requireNonNull(imageSha256, "imageSha256");
            Objects.requireNonNull(networkMode, "networkMode");
            Objects.requireNonNull(seccompProfileSha256, "seccompProfileSha256");
            Objects.requireNonNull(mounts, "mounts");
            mounts = List.copyOf(mounts);
        }
    }

    public IsolationAttestation verify(
            SandboxLaunchRequest request,
            PodmanCommandBuilder.Configuration configuration,
            List<PodmanCommandBuilder.PackageMount> packages,
            PodmanCommandBuilder.StagingMount staging,
            RuntimeObservation observed) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(configuration, "configuration");
        Objects.requireNonNull(packages, "packages");
        Objects.requireNonNull(staging, "staging");
        Objects.requireNonNull(observed, "observed");
        packages = List.copyOf(packages);

        String expectedImageDigest = configuration.workerImage()
                .substring(configuration.workerImage().lastIndexOf("@sha256:") + "@sha256:".length());
        if (!observed.running()
                || observed.containerId().isBlank()
                || !observed.containerId().matches("[a-fA-F0-9]{12,64}")
                || !observed.imageSha256().equals(expectedImageDigest)
                || !observed.rootless()
                || observed.privileged()
                || observed.hostNamespaces()
                || observed.hostCredentialsExposed()
                || !"none".equals(observed.networkMode())
                || !observed.readOnlyRootFilesystem()
                || !observed.noNewPrivileges()
                || !observed.allCapabilitiesDropped()
                || !observed.seccompProfileSha256().equals(configuration.seccompProfileSha256())
                || !within(observed.cpuMillis(), request.policy().maxCpuMillis())
                || !within(observed.memoryBytes(), request.policy().maxMemoryBytes())
                || !within(observed.processLimit(), request.policy().maxProcesses())
                || !within(observed.openFileLimit(), request.policy().maxOpenFiles())
                || !within(observed.writableBytes(), request.policy().maxWritableBytes())
                || observed.writableBytes() > staging.enforcedBytes()) {
            throw new SecurityException("Podman runtime observation does not satisfy the requested sandbox policy");
        }

        verifyMounts(request, packages, staging, observed.mounts());
        return new IsolationAttestation(
                request.policy().mechanism(),
                "podman-inspection",
                request.policy().sha256(),
                true,
                true,
                true,
                true,
                true,
                observed.containerId(),
                observed.imageSha256(),
                observed.cpuMillis(),
                observed.memoryBytes(),
                observed.processLimit(),
                observed.openFileLimit(),
                observed.writableBytes());
    }

    private static void verifyMounts(
            SandboxLaunchRequest request,
            List<PodmanCommandBuilder.PackageMount> packages,
            PodmanCommandBuilder.StagingMount staging,
            List<MountObservation> observed) {
        if (packages.size() != request.verifiedPackageSha256().size()
                || observed.size() != packages.size() + 1) {
            throw new SecurityException("Runtime mount set does not exactly match the authorized package/staging set");
        }
        java.util.Map<String, MountObservation> byDestination = new java.util.HashMap<>();
        for (MountObservation mount : observed) {
            if (byDestination.putIfAbsent(mount.destination(), mount) != null) {
                throw new SecurityException("Runtime reports duplicate container mount destinations");
            }
        }
        for (int i = 0; i < packages.size(); i++) {
            PodmanCommandBuilder.PackageMount expected = packages.get(i);
            String destination = PodmanCommandBuilder.WORKER_IMAGE_PATH + "/packages/" + i;
            MountObservation actual = byDestination.get(destination);
            if (!expected.sha256().equals(request.verifiedPackageSha256().get(i))
                    || actual == null
                    || !actual.source().equals(expected.hostPath())
                    || !actual.readOnly()) {
                throw new SecurityException("Runtime provider-package mount is missing, writable or unexpected");
            }
        }
        MountObservation writable = byDestination.get(PodmanCommandBuilder.STAGING_CONTAINER_PATH);
        if (writable == null
                || !writable.source().equals(staging.hostPath())
                || writable.readOnly()) {
            throw new SecurityException("Runtime staging mount is missing or does not match the authorized workspace");
        }
    }

    private static boolean within(long effective, long requested) {
        return effective > 0 && effective <= requested;
    }

    private static boolean within(int effective, int requested) {
        return effective > 0 && effective <= requested;
    }
}
