package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CgroupV2PathResolverTest {
    private static final String MOUNT_INFO = """
            29 23 0:26 / /sys/fs/cgroup rw,nosuid,nodev,noexec,relatime - cgroup2 cgroup rw
            """;
    private final CgroupV2PathResolver resolver = new CgroupV2PathResolver();

    @Test
    void mapsUnifiedProcessPathBeneathCgroupMount() {
        var result = resolver.resolve(MOUNT_INFO, "0::/user.slice/libpod-abc.scope\n");
        assertEquals(29, result.mountId());
        assertEquals("/sys/fs/cgroup", result.mountPoint().toString());
        assertEquals("/sys/fs/cgroup/user.slice/libpod-abc.scope", result.resolvedCgroupPath().toString());
    }

    @Test
    void preservesMountIdsBeyondTheSignedIntRange() {
        String mountInfo = "4294967311 23 0:26 / /sys/fs/cgroup rw - cgroup2 cgroup rw\\n";
        var result = resolver.resolve(mountInfo, "0::/worker\\n");
        assertEquals(4_294_967_311L, result.mountId());
    }

    @Test
    void accountsForNonRootCgroupMountRoot() {
        String mountInfo = "29 23 0:26 /user.slice /sys/fs/cgroup rw - cgroup2 cgroup rw\n";
        var result = resolver.resolve(mountInfo, "0::/user.slice/libpod-abc.scope\n");
        assertEquals("/sys/fs/cgroup/libpod-abc.scope", result.resolvedCgroupPath().toString());
    }

    @Test
    void decodesProcMountinfoEscapes() {
        String mountInfo = "29 23 0:26 / /sys/fs/cgroup\\040root rw - cgroup2 cgroup rw\n";
        var result = resolver.resolve(mountInfo, "0::/worker\\040scope\n");
        assertEquals("/sys/fs/cgroup root/worker scope", result.resolvedCgroupPath().toString());
    }

    @Test
    void ignoresV1RecordsButRequiresExactlyOneUnifiedRecord() {
        assertEquals("/a/b", resolver.parseUnifiedCgroup("5:cpu,cpuacct:/legacy\n0::/a/b\n").toString());
        assertThrows(IllegalArgumentException.class, () -> resolver.parseUnifiedCgroup("5:cpu:/legacy\n"));
        assertThrows(IllegalArgumentException.class,
                () -> resolver.parseUnifiedCgroup("0::/a\n0::/b\n"));
    }

    @Test
    void rejectsTraversalAndAmbiguousOrMissingMounts() {
        assertThrows(IllegalArgumentException.class,
                () -> resolver.parseUnifiedCgroup("0::/a/../b\n"));
        String scopedMount = "29 23 0:26 /user.slice /sys/fs/cgroup rw - cgroup2 cgroup rw\n";
        assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(scopedMount, "0::/outside/path\n"));
        String duplicateMounts = MOUNT_INFO + MOUNT_INFO.replace("29 23", "30 23");
        assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(duplicateMounts, "0::/worker\n"));
    }

    @Test
    void rejectsMalformedMountRecordsAndEscapes() {
        assertThrows(IllegalArgumentException.class, () -> resolver.parseMountInfo("not mountinfo\n"));
        assertThrows(IllegalArgumentException.class, () -> resolver.parseMountInfo(
                "29 23 0:26 / /sys/fs/cgroup\\777 rw - cgroup2 cgroup rw\n"));
    }
}
