package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProcfsCgroupMetadataReaderTest {
    @Test
    void capturesCurrentLinuxProcessMetadataThroughSecureProcfsHandles() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"));
        try (var root = Files.newDirectoryStream(Path.of("/"))) {
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    root instanceof java.nio.file.SecureDirectoryStream<?>);
        }

        long pid = ProcessHandle.current().pid();
        var snapshot = new ProcfsCgroupMetadataReader().capture(pid);

        assertEquals(pid, snapshot.processIdentity().pid());
        assertTrue(snapshot.processIdentity().startTimeTicks() > 0);
        assertTrue(snapshot.resolution().mountId() > 0);
        assertTrue(snapshot.resolution().processCgroupPath().isAbsolute());
        assertTrue(snapshot.resolution().resolvedCgroupPath()
                .startsWith(snapshot.resolution().mountPoint()));
    }

    @Test
    void rejectsInvalidPidBeforeOpeningProcfs() {
        assertThrows(IllegalArgumentException.class,
                () -> new ProcfsCgroupMetadataReader().capture(0));
    }
}
