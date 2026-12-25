package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PodmanContainerProcessBinderTest {
    private static final String ID = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
    private static final String CGROUP = "/user.slice/libpod-" + ID + ".scope";
    private static final String MOUNTINFO =
            "29 23 0:26 / /sys/fs/cgroup rw,nosuid,nodev,noexec,relatime - cgroup2 cgroup rw\n";

    private final PodmanContainerProcessBinder binder = new PodmanContainerProcessBinder();

    @Test
    void bindsOnlyExactContainerPidAndCgroup() {
        var bound = binder.bind(ID, inspect(ID, 1234), process(1234, 9876, CGROUP));
        assertEquals(ID, bound.containerId());
        assertEquals(1234, bound.pid());
        assertEquals(9876, bound.startTimeTicks());
        assertEquals(Path.of(CGROUP), bound.processCgroupPath());
        assertEquals(Path.of("/sys/fs/cgroup/user.slice/libpod-" + ID + ".scope"), bound.resolvedCgroupPath());
        assertEquals(29, bound.cgroupMountId());
    }

    @Test
    void rejectsShortOrMismatchedContainerIds() {
        assertThrows(SecurityException.class,
                () -> binder.bind(ID.substring(0, 12), inspect(ID, 1234), process(1234, 1, CGROUP)));
        String other = ID.substring(0, 63) + "0";
        assertThrows(SecurityException.class,
                () -> binder.bind(ID, inspect(other, 1234), process(1234, 1, CGROUP)));
    }

    @Test
    void rejectsPidMismatchStoppedContainerAndCgroupMismatch() {
        assertThrows(SecurityException.class,
                () -> binder.bind(ID, inspect(ID, 9999), process(1234, 1, CGROUP)));
        assertThrows(SecurityException.class,
                () -> binder.bind(ID, inspectStopped(ID, 1234), process(1234, 1, CGROUP)));
        assertThrows(SecurityException.class,
                () -> binder.bind(ID, inspect(ID, 1234, "/user.slice/other.scope"), process(1234, 1, CGROUP)));
    }

    @Test
    void rejectsMissingOrUnsafeInspectCgroupPath() {
        assertThrows(SecurityException.class,
                () -> binder.bind(ID, inspect(ID, 1234, null), process(1234, 1, CGROUP)));
        assertThrows(SecurityException.class,
                () -> binder.bind(ID, inspect(ID, 1234, "/user.slice/../escape"), process(1234, 1, CGROUP)));
    }

    @Test
    void revalidationRejectsProcessStartTimeDriftAndContainerReplacement() {
        var bound = binder.bind(ID, inspect(ID, 1234), process(1234, 9876, CGROUP));
        assertDoesNotThrow(() -> binder.verifyStillBound(
                bound, ID, inspect(ID, 1234), process(1234, 9876, CGROUP)));
        assertThrows(SecurityException.class, () -> binder.verifyStillBound(
                bound, ID, inspect(ID, 1234), process(1234, 9877, CGROUP)));
        assertThrows(SecurityException.class, () -> binder.verifyStillBound(
                bound, ID, inspect(ID, 1234), process(1234, 9876, "/user.slice/replaced.scope")));
    }

    private static PodmanInspectParser.ContainerDocument inspect(String id, long pid) {
        return inspect(id, pid, true, CGROUP);
    }

    private static PodmanInspectParser.ContainerDocument inspect(String id, long pid, String cgroupPath) {
        return inspect(id, pid, true, cgroupPath);
    }

    private static PodmanInspectParser.ContainerDocument inspectStopped(String id, long pid) {
        return inspect(id, pid, false, CGROUP);
    }

    private static PodmanInspectParser.ContainerDocument inspect(
            String id, long pid, boolean running, String cgroupPath) {
        return new PodmanInspectParser.ContainerDocument(
                id, "sha256:image", "worker",
                new PodmanInspectParser.ContainerState(running, running ? "running" : "exited", pid, 0L, cgroupPath),
                new PodmanInspectParser.HostConfiguration(
                        "none", true, false, "private", "private", "private", "private",
                        java.util.List.of("ALL"), java.util.List.of(), 1024L, 32L),
                java.util.List.of());
    }

    private static CgroupV2ProcfsReader.ProcessSnapshot process(long pid, long start, String cgroup) {
        return new CgroupV2ProcfsReader.ProcessSnapshot(pid, start, "0::" + cgroup + "\n", MOUNTINFO);
    }
}
