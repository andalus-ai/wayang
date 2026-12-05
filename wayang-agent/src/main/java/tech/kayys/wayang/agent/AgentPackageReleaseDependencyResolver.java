package tech.kayys.wayang.agent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves only explicitly declared definition dependencies against a project's installed packages.
 *
 * <p>This is a planning operation: it performs no download, installation, activation or deployment.
 * The caller remains responsible for authorizing access to the tenant/project before invoking it.</p>
 */
public final class AgentPackageReleaseDependencyResolver {

    private final PackageTrustPolicy trustPolicy;

    public AgentPackageReleaseDependencyResolver(PackageTrustPolicy trustPolicy) {
        this.trustPolicy = Objects.requireNonNull(trustPolicy, "trustPolicy");
    }

    public ReleaseLock resolve(String tenantId, String projectId,
            List<AgentPackageDependencyDeclaration> declarations,
            List<InstalledAgent> installedAgents,
            AgentPackageArtifactCatalog artifactCatalog) {
        requireScope(tenantId, "tenantId");
        requireScope(projectId, "projectId");
        Objects.requireNonNull(artifactCatalog, "artifactCatalog");

        Map<String, InstalledAgent> byInstallation = new LinkedHashMap<>();
        for (InstalledAgent installed : installedAgents == null ? List.<InstalledAgent>of() : installedAgents) {
            Objects.requireNonNull(installed, "installed agent");
            if (!tenantId.equals(installed.tenantId()) || !projectId.equals(installed.projectId())) {
                throw new ResolutionException("Installed Agent Package belongs to a different tenant or project");
            }
            if (byInstallation.putIfAbsent(installed.installationId(), installed) != null) {
                throw new ResolutionException("Ambiguous installation identity: " + installed.installationId());
            }
        }

        List<AgentPackageDependencyDeclaration> requested = declarations == null ? List.of() : declarations;
        List<AgentPackageDependencyDeclaration> ordered = requested.stream()
                .map(d -> Objects.requireNonNull(d, "dependency declaration"))
                .sorted(Comparator.comparing(AgentPackageDependencyDeclaration::alias)).toList();
        Map<String, Boolean> aliases = new LinkedHashMap<>();
        List<ReleaseEntry> entries = new ArrayList<>();

        for (AgentPackageDependencyDeclaration declaration : ordered) {
            if (aliases.putIfAbsent(declaration.alias(), Boolean.TRUE) != null) {
                throw new ResolutionException("Duplicate dependency alias: " + declaration.alias());
            }
            InstalledAgent installed = byInstallation.get(declaration.installationId());
            if (installed == null) {
                throw new ResolutionException("No installed Agent Package for alias '" + declaration.alias()
                        + "' (installation '" + declaration.installationId() + "')");
            }
            if (!declaration.packageId().equals(installed.lock().packageId())) {
                throw new ResolutionException("Installed package identity does not match declaration alias '"
                        + declaration.alias() + "'");
            }
            if (!AgentDependencyResolver.matches(installed.lock().version(), declaration.versionRange())) {
                throw new ResolutionException("Installed version " + installed.lock().version()
                        + " does not satisfy '" + declaration.versionRange() + "' for alias '" + declaration.alias() + "'");
            }
            if (installed.verification() == null || !trustPolicy.isCurrentlyTrusted(installed)) {
                throw new ResolutionException("Agent Package is not currently trusted for alias '" + declaration.alias() + "'");
            }

            addArtifact(entries, artifactCatalog, declaration.alias(), installed.lock().packageId(),
                    installed.lock().version(), installed.lock().artifactSha256(), true, declaration.interfaceId());
            for (AgentPackageLock.LockedDependency dependency : installed.lock().dependencies()) {
                addArtifact(entries, artifactCatalog, declaration.alias(), dependency.packageId(),
                        dependency.version(), dependency.artifactSha256(), false, "");
            }
        }
        return ReleaseLock.create(entries);
    }

    private static void addArtifact(List<ReleaseEntry> entries, AgentPackageArtifactCatalog catalog,
            String rootAlias, String packageId, String version, String digest, boolean root, String interfaceId) {
        AgentPackageArtifactCatalog.ArtifactReference registered = catalog.find(packageId, version)
                .orElseThrow(() -> new ResolutionException("Artifact catalog is missing " + packageId + "@" + version));
        if (!registered.sha256().equalsIgnoreCase(digest)) {
            throw new ResolutionException("Artifact digest mismatch for " + packageId + "@" + version);
        }
        entries.add(new ReleaseEntry(rootAlias, packageId, version, digest, root, interfaceId));
    }

    private static void requireScope(String value, String name) {
        if (value == null || value.isBlank() || value.length() > 128) {
            throw new IllegalArgumentException(name + " is required");
        }
    }

    /** Operator-owned policy hook for checking current publisher/key revocation and trust state. */
    @FunctionalInterface
    public interface PackageTrustPolicy {
        boolean isCurrentlyTrusted(InstalledAgent installedAgent);
    }

    public record ReleaseEntry(String rootAlias, String packageId, String version,
            String artifactSha256, boolean root, String interfaceId) {
        public ReleaseEntry {
            if (rootAlias == null || rootAlias.isBlank() || packageId == null || packageId.isBlank()
                    || version == null || version.isBlank() || artifactSha256 == null
                    || !artifactSha256.matches("(?i)[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Invalid release dependency entry");
            }
            artifactSha256 = artifactSha256.toLowerCase(java.util.Locale.ROOT);
            interfaceId = interfaceId == null ? "" : interfaceId;
            if (root && interfaceId.isBlank()) {
                throw new IllegalArgumentException("Root entries must declare an invocation interface");
            }
            if (!root && !interfaceId.isEmpty()) {
                throw new IllegalArgumentException("Only root entries declare an invocation interface");
            }
        }
    }

    /** Deterministic content-addressed snapshot of all declared roots and their locked dependency closure. */
    public record ReleaseLock(int formatVersion, List<ReleaseEntry> entries, String sha256) {
        public ReleaseLock {
            if (formatVersion != 1) throw new IllegalArgumentException("Unsupported release lock format");
            entries = List.copyOf(entries == null ? List.of() : entries.stream()
                    .sorted(Comparator.comparing(ReleaseEntry::rootAlias)
                            .thenComparing(entry -> !entry.root())
                            .thenComparing(ReleaseEntry::packageId)
                            .thenComparing(ReleaseEntry::version)
                            .thenComparing(ReleaseEntry::artifactSha256)
                            .thenComparing(ReleaseEntry::interfaceId)).toList());
            String expected = digest(formatVersion, entries);
            if (sha256 == null || sha256.isBlank()) sha256 = expected;
            else if (!expected.equalsIgnoreCase(sha256)) {
                throw new IllegalArgumentException("Agent Package release lock digest mismatch");
            } else sha256 = expected;
        }

        static ReleaseLock create(List<ReleaseEntry> entries) {
            return new ReleaseLock(1, entries, null);
        }

        /** Strictly parses and re-hashes a portable lock document before it is consumed by a publisher or store. */
        public static ReleaseLock fromDocument(Map<?, ?> document) {
            Objects.requireNonNull(document, "document");
            if (!"wayang.agent-packages-lock".equals(document.get("format"))
                    || !(document.get("formatVersion") instanceof Number version)
                    || version.doubleValue() != 1.0
                    || !(document.get("entries") instanceof List<?> rawEntries)
                    || !(document.get("sha256") instanceof String digest)) {
                throw new IllegalArgumentException("Malformed or unsupported Agent Package release lock");
            }
            for (Object key : document.keySet()) {
                if (!(key instanceof String name)
                        || !List.of("format", "formatVersion", "entries", "sha256").contains(name)) {
                    throw new IllegalArgumentException("Unknown Agent Package release lock field: " + key);
                }
            }
            List<ReleaseEntry> entries = new ArrayList<>(rawEntries.size());
            for (Object raw : rawEntries) {
                if (!(raw instanceof Map<?, ?> item)
                        || !(item.get("rootAlias") instanceof String rootAlias)
                        || !(item.get("packageId") instanceof String packageId)
                        || !(item.get("version") instanceof String packageVersion)
                        || !(item.get("artifactSha256") instanceof String artifactSha256)
                        || !(item.get("root") instanceof Boolean root)) {
                    throw new IllegalArgumentException("Malformed Agent Package release lock entry");
                }
                String interfaceId = item.get("interfaceId") instanceof String text ? text : "";
                for (Object key : item.keySet()) {
                    if (!(key instanceof String name)
                            || !List.of("rootAlias", "packageId", "version", "artifactSha256", "root", "interfaceId").contains(name)) {
                        throw new IllegalArgumentException("Unknown Agent Package release lock entry field: " + key);
                    }
                }
                entries.add(new ReleaseEntry(rootAlias, packageId, packageVersion, artifactSha256, root, interfaceId));
            }
            return new ReleaseLock(version.intValue(), entries, digest);
        }

        /** Portable JSON-compatible representation for inclusion in a generated release. */
        public Map<String, Object> toDocument() {
            Map<String, Object> document = new LinkedHashMap<>();
            document.put("format", "wayang.agent-packages-lock");
            document.put("formatVersion", formatVersion);
            document.put("entries", entries.stream().map(entry -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("rootAlias", entry.rootAlias());
                item.put("packageId", entry.packageId());
                item.put("version", entry.version());
                item.put("artifactSha256", entry.artifactSha256());
                item.put("root", entry.root());
                if (entry.root()) item.put("interfaceId", entry.interfaceId());
                return java.util.Collections.unmodifiableMap(item);
            }).toList());
            document.put("sha256", sha256);
            return java.util.Collections.unmodifiableMap(document);
        }

        private static void appendField(StringBuilder target, String value) {
            target.append(value.length()).append(':').append(value);
        }

        private static String digest(int version, List<ReleaseEntry> entries) {
            StringBuilder canonical = new StringBuilder("wayang.agent-package-release-lock\n").append(version).append('\n');
            entries.forEach(e -> {
                appendField(canonical, e.rootAlias());
                appendField(canonical, e.packageId());
                appendField(canonical, e.version());
                appendField(canonical, e.artifactSha256());
                appendField(canonical, e.root() ? "1" : "0");
                appendField(canonical, e.interfaceId());
                canonical.append('\n');
            });
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 is unavailable", e);
            }
        }
    }

    public static final class ResolutionException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        public ResolutionException(String message) { super(message); }
    }
}
