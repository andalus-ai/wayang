package tech.kayys.wayang.generator.host.sandbox;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Linux mount-namespace link while bracketing the path lookup with
 * procfs PID/start-time checks. This is a bounded identity observation, not a
 * pidfd-pinned namespace handle.
 */
public final class ProcMountNamespaceIdentityReader {
    private static final Pattern MOUNT_NAMESPACE = Pattern.compile("mnt:\\[([0-9]+)\\]");
    private final ProcfsProcessIdentityReader processReader;

    public record NamespaceIdentity(
            LinuxProcStatParser.ProcessIdentity processIdentity,
            long namespaceInode) {
        public NamespaceIdentity {
            Objects.requireNonNull(processIdentity, "processIdentity");
            if (namespaceInode <= 0) throw new IllegalArgumentException("Mount namespace inode must be positive");
        }
    }

    public ProcMountNamespaceIdentityReader() {
        this(new ProcfsProcessIdentityReader());
    }

    public ProcMountNamespaceIdentityReader(ProcfsProcessIdentityReader processReader) {
        this.processReader = Objects.requireNonNull(processReader, "processReader");
    }

    public NamespaceIdentity capture(long pid) throws IOException {
        LinuxProcStatParser.ProcessIdentity before = processReader.capture(pid);
        Path namespaceLink = Path.of("/proc", Long.toString(pid), "ns", "mnt");
        Path target = Files.readSymbolicLink(namespaceLink);
        long inode = parseNamespaceInode(target.toString());
        processReader.verifyUnchanged(before);
        return new NamespaceIdentity(before, inode);
    }

    static long parseNamespaceInode(String target) {
        Objects.requireNonNull(target, "target");
        Matcher matcher = MOUNT_NAMESPACE.matcher(target);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Unexpected mount namespace link target");
        }
        try {
            long inode = Long.parseLong(matcher.group(1));
            if (inode <= 0) throw new IllegalArgumentException("Mount namespace inode must be positive");
            return inode;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("Mount namespace inode exceeds the supported range", failure);
        }
    }
}
