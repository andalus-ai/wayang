package tech.kayys.wayang.generator.host.sandbox;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Requires the target process and inspector to report the same mount namespace,
 * then matches the target cgroup2 mount record to the inspector's mountinfo.
 *
 * <p>This verifies procfs namespace/mount-record correspondence only. It does
 * not prove that a later filesystem open resolves to that mount ID.</p>
 */
public final class CgroupMountNamespaceVerifier {
    public record VerifiedCgroupMount(
            long mountNamespaceInode,
            long mountId,
            Path mountRoot,
            Path hostMountPoint,
            Path processCgroupPath,
            Path hostResolvedCgroupPath) {
        public VerifiedCgroupMount {
            if (mountNamespaceInode <= 0 || mountId <= 0) {
                throw new IllegalArgumentException("Namespace inode and mount ID must be positive");
            }
            Objects.requireNonNull(mountRoot, "mountRoot");
            Objects.requireNonNull(hostMountPoint, "hostMountPoint");
            Objects.requireNonNull(processCgroupPath, "processCgroupPath");
            Objects.requireNonNull(hostResolvedCgroupPath, "hostResolvedCgroupPath");
            if (!hostResolvedCgroupPath.startsWith(hostMountPoint)) {
                throw new IllegalArgumentException("Resolved host cgroup path escapes the verified mount point");
            }
        }
    }

    private final CgroupV2PathResolver resolver;

    public CgroupMountNamespaceVerifier() {
        this(new CgroupV2PathResolver());
    }

    public CgroupMountNamespaceVerifier(CgroupV2PathResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    public VerifiedCgroupMount verify(
            ProcMountNamespaceIdentityReader.NamespaceIdentity targetNamespace,
            ProcMountNamespaceIdentityReader.NamespaceIdentity inspectorNamespace,
            ProcfsCgroupMetadataReader.Snapshot targetSnapshot,
            ProcfsCgroupMetadataReader.MountInfoSnapshot inspectorMountInfo) {
        Objects.requireNonNull(targetNamespace, "targetNamespace");
        Objects.requireNonNull(inspectorNamespace, "inspectorNamespace");
        Objects.requireNonNull(targetSnapshot, "targetSnapshot");
        Objects.requireNonNull(inspectorMountInfo, "inspectorMountInfo");
        if (!targetNamespace.processIdentity().equals(targetSnapshot.processIdentity())) {
            throw new IllegalStateException("Target namespace identity does not belong to the supplied cgroup snapshot");
        }
        if (!inspectorNamespace.processIdentity().equals(inspectorMountInfo.processIdentity())) {
            throw new IllegalStateException("Inspector namespace identity does not belong to the supplied mountinfo snapshot");
        }
        CgroupV2PathResolver.Resolution targetResolution = targetSnapshot.resolution();
        if (targetNamespace.namespaceInode() != inspectorNamespace.namespaceInode()) {
            throw new IllegalStateException("Target and inspector use different mount namespaces");
        }
        if (targetNamespace.processIdentity().pid() <= 0
                || inspectorNamespace.processIdentity().pid() <= 0) {
            throw new IllegalArgumentException("Process identities must contain positive PIDs");
        }

        List<CgroupV2PathResolver.Cgroup2Mount> matches = resolver.parseMountInfo(inspectorMountInfo.content())
                .stream()
                .filter(mount -> mount.mountId() == targetResolution.mountId())
                .toList();
        if (matches.size() != 1) {
            throw new IllegalStateException("Target cgroup2 mount ID is absent or ambiguous in inspector mountinfo");
        }
        CgroupV2PathResolver.Cgroup2Mount hostMount = matches.getFirst();
        if (!hostMount.root().equals(targetResolution.mountRoot())
                || !hostMount.mountPoint().equals(targetResolution.mountPoint())) {
            throw new IllegalStateException("Target and inspector cgroup2 mount records do not match");
        }

        if (!targetResolution.processCgroupPath().startsWith(targetResolution.mountRoot())) {
            throw new IllegalStateException("Process cgroup path is outside the verified mount root");
        }
        Path relative = targetResolution.mountRoot().relativize(targetResolution.processCgroupPath());
        Path hostResolved = hostMount.mountPoint().resolve(relative).normalize();
        if (!hostResolved.startsWith(hostMount.mountPoint())
                || !hostResolved.equals(targetResolution.resolvedCgroupPath())) {
            throw new IllegalStateException("Resolved cgroup path is inconsistent with the verified mount");
        }
        return new VerifiedCgroupMount(
                targetNamespace.namespaceInode(),
                hostMount.mountId(),
                hostMount.root(),
                hostMount.mountPoint(),
                targetResolution.processCgroupPath(),
                hostResolved);
    }
}
