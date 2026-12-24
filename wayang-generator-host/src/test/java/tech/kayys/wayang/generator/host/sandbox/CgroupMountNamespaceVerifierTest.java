package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CgroupMountNamespaceVerifierTest {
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

    @Test
    void verifiesSameNamespaceAndExactCgroupMountRecord() {
        var verified = new CgroupMountNamespaceVerifier().verify(
                namespace(420, 4026531840L),
                namespace(100, 4026531840L),
                resolution(),
                MOUNTINFO);

        assertEquals(4026531840L, verified.mountNamespaceInode());
        assertEquals(31, verified.mountId());
        assertEquals(Path.of("/sys/fs/cgroup/tenant-a/workers"), verified.hostResolvedCgroupPath());
    }

    @Test
    void rejectsDifferentMountNamespaces() {
        assertThrows(IllegalStateException.class, () -> new CgroupMountNamespaceVerifier().verify(
                namespace(420, 100), namespace(100, 101), resolution(), MOUNTINFO));
    }

    @Test
    void rejectsMissingMountId() {
        String differentId = MOUNTINFO.replace("31 20", "32 20");
        assertThrows(IllegalStateException.class, () -> new CgroupMountNamespaceVerifier().verify(
                namespace(420, 100), namespace(100, 100), resolution(), differentId));
    }

    @Test
    void rejectsMismatchedMountPointEvenWhenMountIdMatches() {
        String differentMount = MOUNTINFO.replace("/sys/fs/cgroup", "/alternate/cgroup");
        assertThrows(IllegalStateException.class, () -> new CgroupMountNamespaceVerifier().verify(
                namespace(420, 100), namespace(100, 100), resolution(), differentMount));
    }

    @Test
    void comparesCurrentProcessNamespaceAndMountRecordsUsingSecureProcfsMetadata() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"));
        long pid = ProcessHandle.current().pid();
        var metadataReader = new ProcfsCgroupMetadataReader();
        var processSnapshot = metadataReader.capture(pid);
        String inspectorMountInfo = metadataReader.readMountInfo(pid);
        var namespace = new ProcMountNamespaceIdentityReader().capture(pid);

        var verified = new CgroupMountNamespaceVerifier().verify(
                namespace, namespace, processSnapshot.resolution(), inspectorMountInfo);

        assertEquals(processSnapshot.resolution().mountId(), verified.mountId());
        assertEquals(processSnapshot.resolution().mountPoint(), verified.hostMountPoint());
        assertEquals(processSnapshot.resolution().resolvedCgroupPath(), verified.hostResolvedCgroupPath());
    }
}
