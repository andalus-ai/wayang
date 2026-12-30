package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CgroupMountNamespaceVerifierTest {
    private static final String LARGE_MOUNTINFO =
            "4294967311 20 0:28 / /sys/fs/cgroup rw - cgroup2 cgroup rw";
    private static final String MOUNTINFO =
            "31 20 0:28 / /sys/fs/cgroup rw,nosuid,nodev,noexec,relatime - cgroup2 cgroup rw";

    private static ProcMountNamespaceIdentityReader.NamespaceIdentity namespace(long pid, long inode) {
        return new ProcMountNamespaceIdentityReader.NamespaceIdentity(
                new LinuxProcStatParser.ProcessIdentity(pid, 100), inode);
    }

    private static CgroupV2PathResolver.Resolution resolution() {
        return new CgroupV2PathResolver.Resolution(
                31, Path.of("/"), Path.of("/sys/fs/cgroup"),
                Path.of("/tenant-a/workers"), Path.of("/sys/fs/cgroup/tenant-a/workers"));
    }

    private static ProcfsCgroupMetadataReader.Snapshot snapshot(long pid) {
        return new ProcfsCgroupMetadataReader.Snapshot(
                new LinuxProcStatParser.ProcessIdentity(pid, 100), resolution());
    }

    private static ProcfsCgroupMetadataReader.MountInfoSnapshot mountInfo(long pid, String content) {
        return new ProcfsCgroupMetadataReader.MountInfoSnapshot(
                new LinuxProcStatParser.ProcessIdentity(pid, 100), content);
    }

    @Test
    void verifiesSameNamespaceAndExactCgroupMountRecord() {
        var verified = new CgroupMountNamespaceVerifier().verify(
                namespace(420, 4026531840L),
                namespace(100, 4026531840L),
                snapshot(420),
                mountInfo(100, MOUNTINFO));

        assertEquals(4026531840L, verified.mountNamespaceInode());
        assertEquals(31, verified.mountId());
        assertEquals(Path.of("/sys/fs/cgroup/tenant-a/workers"), verified.hostResolvedCgroupPath());
    }

    @Test
    void verifiesMountIdsBeyondTheSignedIntRange() {
        var largeResolution = new CgroupV2PathResolver.Resolution(
                4_294_967_311L, Path.of("/"), Path.of("/sys/fs/cgroup"),
                Path.of("/tenant-a/workers"), Path.of("/sys/fs/cgroup/tenant-a/workers"));
        var largeSnapshot = new ProcfsCgroupMetadataReader.Snapshot(
                new LinuxProcStatParser.ProcessIdentity(420, 100), largeResolution);
        var verified = new CgroupMountNamespaceVerifier().verify(
                namespace(420, 4026531840L), namespace(100, 4026531840L),
                largeSnapshot, mountInfo(100, LARGE_MOUNTINFO));
        assertEquals(4_294_967_311L, verified.mountId());
    }

    @Test
    void rejectsDifferentMountNamespaces() {
        assertThrows(IllegalStateException.class, () -> new CgroupMountNamespaceVerifier().verify(
                namespace(420, 100), namespace(100, 101), snapshot(420), mountInfo(100, MOUNTINFO)));
    }

    @Test
    void rejectsMissingMountId() {
        String differentId = MOUNTINFO.replace("31 20", "32 20");
        assertThrows(IllegalStateException.class, () -> new CgroupMountNamespaceVerifier().verify(
                namespace(420, 100), namespace(100, 100), snapshot(420), mountInfo(100, differentId)));
    }

    @Test
    void rejectsMismatchedMountPointEvenWhenMountIdMatches() {
        String differentMount = MOUNTINFO.replace("/sys/fs/cgroup", "/alternate/cgroup");
        assertThrows(IllegalStateException.class, () -> new CgroupMountNamespaceVerifier().verify(
                namespace(420, 100), namespace(100, 100), snapshot(420), mountInfo(100, differentMount)));
    }

    @Test
    void comparesCurrentProcessNamespaceAndMountRecordsUsingSecureProcfsMetadata() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"));
        long pid = ProcessHandle.current().pid();
        var metadataReader = new ProcfsCgroupMetadataReader();
        var processSnapshot = metadataReader.capture(pid);
        var inspectorMountInfo = metadataReader.readMountInfo(pid);
        var namespace = new ProcMountNamespaceIdentityReader().capture(pid);

        var verified = new CgroupMountNamespaceVerifier().verify(
                namespace, namespace, processSnapshot, inspectorMountInfo);

        assertEquals(processSnapshot.resolution().mountId(), verified.mountId());
        assertEquals(processSnapshot.resolution().mountPoint(), verified.hostMountPoint());
        assertEquals(processSnapshot.resolution().resolvedCgroupPath(), verified.hostResolvedCgroupPath());
    }
}
