package tech.kayys.wayang.generator.host.sandbox;

import java.util.Locale;
import java.util.Objects;

/**
 * Binds a requested full container ID and Podman inspect snapshot to a positive
 * running host PID, then checks that the host PID still has the same procfs
 * start-time identity after dependent inspection work.
 */
public final class PodmanContainerIdentityVerifier {
    public record BoundContainer(
            String containerId,
            long pid,
            LinuxProcStatParser.ProcessIdentity processIdentity) {
        public BoundContainer {
            Objects.requireNonNull(containerId, "containerId");
            Objects.requireNonNull(processIdentity, "processIdentity");
            if (pid <= 0 || processIdentity.pid() != pid) {
                throw new IllegalArgumentException("Bound PID and process identity do not match");
            }
        }
    }

    public BoundContainer bind(
            String requestedContainerId,
            PodmanInspectParser.ContainerDocument document,
            ProcfsProcessIdentityReader processReader) throws java.io.IOException {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(processReader, "processReader");
        String requested = normalizeId(requestedContainerId);
        String inspected = normalizeId(document.id());
        if (!requested.equals(inspected)) {
            throw new IllegalArgumentException("Podman inspect returned a different container ID");
        }
        PodmanInspectParser.ContainerState state = document.state();
        if (!Boolean.TRUE.equals(state.running()) || state.pid() == null || state.pid() <= 0) {
            throw new IllegalStateException("Container is not running with a valid host PID");
        }
        LinuxProcStatParser.ProcessIdentity identity = processReader.capture(state.pid());
        return new BoundContainer(inspected, state.pid(), identity);
    }

    public void verifyStillBound(BoundContainer bound, PodmanInspectParser.ContainerDocument latestInspect,
            ProcfsProcessIdentityReader processReader) throws java.io.IOException {
        Objects.requireNonNull(bound, "bound");
        Objects.requireNonNull(latestInspect, "latestInspect");
        Objects.requireNonNull(processReader, "processReader");
        if (!bound.containerId().equals(normalizeId(latestInspect.id()))
                || !Boolean.TRUE.equals(latestInspect.state().running())
                || latestInspect.state().pid() == null
                || latestInspect.state().pid() != bound.pid()) {
            throw new IllegalStateException("Container identity or host PID changed during inspection");
        }
        processReader.verifyUnchanged(bound.processIdentity());
    }

    private static String normalizeId(String id) {
        if (id == null || !id.matches("[a-fA-F0-9]{12,64}")) {
            throw new IllegalArgumentException("A full hexadecimal container ID is required");
        }
        return id.toLowerCase(Locale.ROOT);
    }
}
