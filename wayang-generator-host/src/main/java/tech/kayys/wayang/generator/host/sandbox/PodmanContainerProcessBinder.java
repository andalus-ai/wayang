package tech.kayys.wayang.generator.host.sandbox;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * Binds a stable procfs process snapshot to a specific Podman inspect result.
 *
 * <p>The caller must supply {@code State.CgroupPath} from the same strict
 * inspect document. We require exact cgroup-path equality rather than guessing
 * at Podman/systemd naming conventions or accepting a substring/short ID.</p>
 *
 * <p>This is a fail-closed consistency check, not cryptographic authentication
 * of the Podman daemon or host kernel. The returned identity must remain bound
 * through every subsequent resource read.</p>
 */
public final class PodmanContainerProcessBinder {
    private final CgroupV2PathResolver pathResolver;

    public PodmanContainerProcessBinder() {
        this(new CgroupV2PathResolver());
    }

    PodmanContainerProcessBinder(CgroupV2PathResolver pathResolver) {
        this.pathResolver = Objects.requireNonNull(pathResolver, "pathResolver");
    }

    public record BoundProcess(
            String containerId,
            long pid,
            long startTimeTicks,
            Path processCgroupPath,
            Path resolvedCgroupPath,
            int cgroupMountId) {
        public BoundProcess {
            Objects.requireNonNull(containerId, "containerId");
            Objects.requireNonNull(processCgroupPath, "processCgroupPath");
            Objects.requireNonNull(resolvedCgroupPath, "resolvedCgroupPath");
            if (!containerId.matches("[a-f0-9]{64}") || pid <= 0 || startTimeTicks <= 0 || cgroupMountId <= 0) {
                throw new IllegalArgumentException("Bound process identity is incomplete");
            }
        }
    }

    public BoundProcess bind(
            String expectedFullContainerId,
            PodmanInspectParser.ContainerDocument inspect,
            String inspectedCgroupPath,
            CgroupV2ProcfsReader.ProcessSnapshot process) {
        String expectedId = normalizeFullId(expectedFullContainerId);
        Objects.requireNonNull(inspect, "inspect");
        Objects.requireNonNull(process, "process");

        String inspectedId = normalizeFullId(inspect.id());
        if (!expectedId.equals(inspectedId)) {
            throw new SecurityException("Podman inspect container ID does not match the requested container");
        }
        if (!Boolean.TRUE.equals(inspect.state().running())
                || inspect.state().pid() == null
                || inspect.state().pid() <= 0
                || inspect.state().pid() != process.pid()) {
            throw new SecurityException("Podman inspect PID does not match the live procfs process");
        }

        Path expectedCgroup = requireAbsoluteNormalized(inspectedCgroupPath, "Podman State.CgroupPath");
        Path processCgroup = pathResolver.parseUnifiedCgroup(process.cgroup());
        if (!expectedCgroup.equals(processCgroup)) {
            throw new SecurityException("Procfs process cgroup does not exactly match Podman State.CgroupPath");
        }

        CgroupV2PathResolver.Resolution resolution =
                pathResolver.resolve(process.mountInfo(), process.cgroup());
        return new BoundProcess(
                expectedId, process.pid(), process.startTimeTicks(),
                processCgroup, resolution.resolvedCgroupPath(), resolution.mountId());
    }

    /**
     * Revalidates a previously bound process against fresh inspect and procfs
     * snapshots. Any PID reuse, container replacement, or cgroup movement fails.
     */
    public void verifyStillBound(
            BoundProcess bound,
            String expectedFullContainerId,
            PodmanInspectParser.ContainerDocument freshInspect,
            String freshInspectedCgroupPath,
            CgroupV2ProcfsReader.ProcessSnapshot freshProcess) {
        Objects.requireNonNull(bound, "bound");
        BoundProcess fresh = bind(
                expectedFullContainerId, freshInspect, freshInspectedCgroupPath, freshProcess);
        if (!bound.equals(fresh)) {
            throw new SecurityException("Podman container/process identity changed during inspection");
        }
    }

    private static String normalizeFullId(String value) {
        if (value == null || !value.matches("(?i)[a-f0-9]{64}")) {
            throw new SecurityException("A full 64-character hexadecimal container ID is required");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static Path requireAbsoluteNormalized(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new SecurityException(field + " is required for process/container binding");
        }
        try {
            Path path = Path.of(value);
            if (!path.isAbsolute() || !path.normalize().equals(path)) {
                throw new SecurityException(field + " must be absolute and normalized");
            }
            for (Path component : path) {
                if (".".equals(component.toString()) || "..".equals(component.toString())) {
                    throw new SecurityException(field + " contains a traversal component");
                }
            }
            return path;
        } catch (RuntimeException failure) {
            if (failure instanceof SecurityException security) throw security;
            throw new SecurityException(field + " is invalid", failure);
        }
    }
}
