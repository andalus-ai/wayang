package tech.kayys.wayang.generator.host.sandbox;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parses procfs cgroup-v2 metadata and maps a process cgroup path into a
 * cgroup2 mount namespace.
 *
 * <p>This class performs lexical resolution only. It does not read procfs,
 * verify the PID/container identity, inspect filesystem objects, or protect
 * against concurrent mount/symlink replacement. A host inspector must obtain
 * the input from trusted procfs reads and independently validate every path
 * component before reading resource-control files.</p>
 */
public final class CgroupV2PathResolver {
    private static final int MAX_METADATA_CHARS = 1_048_576;

    public record Cgroup2Mount(long mountId, Path root, Path mountPoint) {
        public Cgroup2Mount {
            if (mountId <= 0) {
                throw new IllegalArgumentException("Mount ID must be positive");
            }
            root = requireSafeAbsolutePath(root, "mount root");
            mountPoint = requireSafeAbsolutePath(mountPoint, "mount point");
        }
    }

    public record Resolution(
            long mountId,
            Path mountRoot,
            Path mountPoint,
            Path processCgroupPath,
            Path resolvedCgroupPath) {
        public Resolution {
            if (mountId <= 0) throw new IllegalArgumentException("Mount ID must be positive");
            mountRoot = requireSafeAbsolutePath(mountRoot, "mount root");
            mountPoint = requireSafeAbsolutePath(mountPoint, "mount point");
            processCgroupPath = requireSafeAbsolutePath(processCgroupPath, "process cgroup path");
            resolvedCgroupPath = requireSafeAbsolutePath(resolvedCgroupPath, "resolved cgroup path");
            if (!resolvedCgroupPath.startsWith(mountPoint)) {
                throw new IllegalArgumentException("Resolved cgroup path escapes its mount point");
            }
        }
    }

    /**
     * Parses /proc/self/mountinfo and returns only cgroup2 mounts.
     * Mountinfo octal escapes are decoded according to procfs conventions.
     */
    public List<Cgroup2Mount> parseMountInfo(String mountInfo) {
        requireBounded(mountInfo, "mountinfo");
        List<Cgroup2Mount> mounts = new ArrayList<>();
        String[] lines = mountInfo.split("\n", -1);
        for (String line : lines) {
            if (line.isEmpty()) continue;
            String[] fields = line.split(" ");
            int separator = separatorIndex(fields);
            if (separator < 6 || fields.length <= separator + 3) {
                throw invalid("Malformed mountinfo record");
            }
            if (!"cgroup2".equals(fields[separator + 1])) continue;
            long mountId = positiveLong(fields[0], "mount ID");
            Path root = absoluteProcPath(decodeProcfsEscapes(fields[3]), "mount root");
            Path mountPoint = absoluteProcPath(decodeProcfsEscapes(fields[4]), "mount point");
            mounts.add(new Cgroup2Mount(mountId, root, mountPoint));
        }
        return List.copyOf(mounts);
    }

    /**
     * Parses /proc/<pid>/cgroup and returns its single unified-hierarchy path.
     * Controller-specific v1 records are ignored.
     */
    public Path parseUnifiedCgroup(String processCgroup) {
        requireBounded(processCgroup, "process cgroup");
        Path unified = null;
        String[] lines = processCgroup.split("\n", -1);
        for (String line : lines) {
            if (line.isEmpty()) continue;
            int first = line.indexOf(':');
            int second = first < 0 ? -1 : line.indexOf(':', first + 1);
            if (first < 0 || second < 0) {
                throw invalid("Malformed /proc/<pid>/cgroup record");
            }
            String hierarchy = line.substring(0, first);
            String controllers = line.substring(first + 1, second);
            String path = line.substring(second + 1);
            if ("0".equals(hierarchy) && controllers.isEmpty()) {
                if (unified != null) throw invalid("Duplicate unified cgroup record");
                unified = absoluteProcPath(decodeProcfsEscapes(path), "process cgroup path");
            }
        }
        if (unified == null) {
            throw invalid("No unified cgroup v2 record found for process");
        }
        return unified;
    }

    /**
     * Maps a process cgroup path to exactly one cgroup2 mount.
     * Multiple matching mounts are rejected rather than guessed.
     */
    public Resolution resolve(String mountInfo, String processCgroup) {
        List<Cgroup2Mount> mounts = parseMountInfo(mountInfo);
        Path processPath = parseUnifiedCgroup(processCgroup);
        List<Resolution> matches = new ArrayList<>();
        for (Cgroup2Mount mount : mounts) {
            if (!processPath.startsWith(mount.root())) continue;
            Path relative = mount.root().relativize(processPath);
            Path resolved = mount.mountPoint().resolve(relative).normalize();
            if (!resolved.startsWith(mount.mountPoint())) {
                throw invalid("Resolved cgroup path escapes the cgroup2 mount");
            }
            matches.add(new Resolution(mount.mountId(), mount.root(), mount.mountPoint(), processPath, resolved));
        }
        if (matches.isEmpty()) {
            throw invalid("No cgroup2 mount exposes the process cgroup path");
        }
        if (matches.size() != 1) {
            throw invalid("Process cgroup path maps to multiple cgroup2 mounts");
        }
        return matches.getFirst();
    }

    private static int separatorIndex(String[] fields) {
        for (int i = 6; i < fields.length; i++) {
            if ("-".equals(fields[i])) return i;
        }
        return -1;
    }

    private static String decodeProcfsEscapes(String value) {
        StringBuilder decoded = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current != '\\') {
                decoded.append(current);
                continue;
            }
            if (i + 3 >= value.length()) throw invalid("Truncated mountinfo escape");
            String escape = value.substring(i + 1, i + 4);
            switch (escape) {
                case "040" -> decoded.append(' ');
                case "011" -> decoded.append('\t');
                case "012" -> decoded.append('\n');
                case "134" -> decoded.append('\\');
                default -> throw invalid("Unsupported mountinfo escape");
            }
            i += 3;
        }
        return decoded.toString();
    }

    private static Path absoluteProcPath(String value, String field) {
        if (value == null || value.isEmpty() || !value.startsWith("/")) {
            throw invalid(field + " must be an absolute path");
        }
        Path path;
        try {
            path = Path.of(value);
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException(field + " is invalid", failure);
        }
        return requireSafeAbsolutePath(path, field);
    }

    private static Path requireSafeAbsolutePath(Path path, String field) {
        Objects.requireNonNull(path, field);
        if (!path.isAbsolute() || !path.normalize().equals(path)) {
            throw invalid(field + " must be absolute and normalized");
        }
        for (Path component : path) {
            String name = component.toString();
            if (".".equals(name) || "..".equals(name)) {
                throw invalid(field + " contains a traversal component");
            }
        }
        return path;
    }

    private static long positiveLong(String value, String field) {
        if (value == null || !value.matches("[0-9]+")) throw invalid(field + " must be decimal");
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0) throw invalid(field + " must be positive");
            return parsed;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(field + " exceeds the supported range", failure);
        }
    }

    private static void requireBounded(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isEmpty() || value.length() > MAX_METADATA_CHARS) {
            throw invalid(field + " is empty or exceeds the metadata size limit");
        }
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
