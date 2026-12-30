package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProcMountNamespaceIdentityReaderTest {
    @Test
    void parsesKernelMountNamespaceLinkTargets() {
        assertEquals(4026531840L,
                ProcMountNamespaceIdentityReader.parseNamespaceInode("mnt:[4026531840]"));
    }

    @Test
    void rejectsMalformedOrOverflowingNamespaceTargets() {
        assertThrows(IllegalArgumentException.class,
                () -> ProcMountNamespaceIdentityReader.parseNamespaceInode("mnt:[0]"));
        assertThrows(IllegalArgumentException.class,
                () -> ProcMountNamespaceIdentityReader.parseNamespaceInode("pid:[4026531840]"));
        assertThrows(IllegalArgumentException.class,
                () -> ProcMountNamespaceIdentityReader.parseNamespaceInode("mnt:[999999999999999999999]"));
    }

    @Test
    void capturesCurrentProcessMountNamespaceOnLinux() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"));
        var identity = new ProcMountNamespaceIdentityReader().capture(ProcessHandle.current().pid());
        assertEquals(ProcessHandle.current().pid(), identity.processIdentity().pid());
        assertTrue(identity.namespaceInode() > 0);
    }
}
