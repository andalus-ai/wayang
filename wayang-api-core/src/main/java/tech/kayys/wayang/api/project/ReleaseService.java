package tech.kayys.wayang.api.project;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.CapabilityPackRegistry;
import tech.kayys.wayang.api.definition.EngineAdapterRegistry;
import tech.kayys.wayang.api.definition.DefinitionRequirementExtractorRegistry;
import tech.kayys.wayang.api.definition.NodeDescriptorRegistry;
import tech.kayys.wayang.runtime.ComponentRegistry;
import tech.kayys.wayang.runtime.Extensions;
import tech.kayys.wayang.runtime.Profile;
import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;
import tech.kayys.wayang.agent.AgentPackageDependencyDeclaration;
import tech.kayys.wayang.agent.AgentPackageReleaseDependencyResolver;
import tech.kayys.wayang.agent.InstalledAgent;
import tech.kayys.wayang.agent.AgentPackageReleaseDependencyResolver.ReleaseLock;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import tech.kayys.wayang.publish.Publisher;
import tech.kayys.wayang.publish.ReleaseOptions;
import tech.kayys.wayang.runtime.json.Json;

/**
 * The second phase of a project's life: from what was designed to something you can run without this server. It exports the
 * <em>published</em> versions of a project as a bundle (no drafts, no triggers, no secret values, only the settings the workflows
 * use) and hands that to the {@link Publisher}, which generates a standalone or service project that depends only on what the
 * workflows use. The generated project is a download; nothing is deployed from here.
 */
public final class ReleaseService {

    /** What a release would contain, without building it. */
    public record Plan(String bundleSha256, List<String> processes, List<String> components, List<String> connectors, boolean usesAgents, List<String> requiredSecrets,
            List<String> requiredConfig, List<String> files, List<String> notes, String target, String artifactId, String version,
            Map<String, Object> dependencyGraph, Map<String, Object> agentDelegation) {
        /** Retains the original constructor for source compatibility with existing Plan consumers. */
        public Plan(String bundleSha256, List<String> processes, List<String> components, List<String> connectors,
                boolean usesAgents, List<String> requiredSecrets, List<String> requiredConfig, List<String> files,
                List<String> notes, String target, String artifactId, String version,
                Map<String, Object> dependencyGraph) {
            this(bundleSha256, processes, components, connectors, usesAgents, requiredSecrets, requiredConfig,
                    files, notes, target, artifactId, version, dependencyGraph, Map.of());
        }
    }

    /** @param sha256 of the archive; @param signature HMAC proving it came from a server holding the signing key, null without one */
    public record Release(Plan plan, byte[] zip, String filename, String sha256, String signature,
            String publicSignature, String keyId, String releaseId) {
    }

    /** Authorized archive download; bytes are re-verified against the immutable release record digest. */
    public record ReleaseDownload(byte[] zip, String filename, String sha256, String releaseId,
            String publicSignature, String keyId) {
        public ReleaseDownload {
            zip = java.util.Objects.requireNonNull(zip, "zip").clone();
        }

        @Override
        public byte[] zip() {
            return zip.clone();
        }
    }

    private final WorkspaceService workspace;
    private final WayangApi api;
    private final String wayangVersion;
    private final CapabilityPackRegistry capabilityPacks;
    private final NodeDescriptorRegistry nodeDescriptors;
    private final EngineAdapterRegistry engineAdapters;
    private final DefinitionRequirementExtractorRegistry requirementExtractors;
    private volatile ReleaseSigner signer; // optional public-key signer
    private volatile InstalledAgentStore installedAgents;
    private volatile AgentPackageArtifactCatalog agentPackageArtifacts;
    private volatile AgentPackageReleaseDependencyResolver.PackageTrustPolicy packageTrustPolicy;
    private volatile ReleaseRecordStore releaseRecords;
    private volatile ReleaseArchiveStore releaseArchives;

    public ReleaseService(WorkspaceService workspace, WayangApi api, String wayangVersion) {
        this(workspace, api, wayangVersion, CapabilityPackRegistry.load(), EngineAdapterRegistry.load(),
                DefinitionRequirementExtractorRegistry.load());
    }

    /** Explicit trusted registry injection for embedded deployments and deterministic release tests. */
    public ReleaseService(WorkspaceService workspace, WayangApi api, String wayangVersion,
            CapabilityPackRegistry capabilityPacks, EngineAdapterRegistry engineAdapters) {
        this(workspace, api, wayangVersion, capabilityPacks, engineAdapters, DefinitionRequirementExtractorRegistry.load());
    }

    /**
     * Fully composed trusted registry injection. Discovery happens once when the service is composed,
     * not for every plan or release operation.
     */
    public ReleaseService(WorkspaceService workspace, WayangApi api, String wayangVersion,
            CapabilityPackRegistry capabilityPacks, EngineAdapterRegistry engineAdapters,
            DefinitionRequirementExtractorRegistry requirementExtractors) {
        this.workspace = java.util.Objects.requireNonNull(workspace, "workspace");
        this.api = java.util.Objects.requireNonNull(api, "api");
        this.wayangVersion = java.util.Objects.requireNonNull(wayangVersion, "wayangVersion");
        this.capabilityPacks = java.util.Objects.requireNonNull(capabilityPacks, "capabilityPacks");
        this.nodeDescriptors = NodeDescriptorRegistry.fromCapabilityPacks(capabilityPacks);
        this.engineAdapters = java.util.Objects.requireNonNull(engineAdapters, "engineAdapters");
        this.requirementExtractors = java.util.Objects.requireNonNull(requirementExtractors, "requirementExtractors");
    }

    /** Also sign every archive with an Ed25519 key anyone can verify with the public key. */
    public ReleaseService withSigner(ReleaseSigner signer) {
        this.signer = signer;
        return this;
    }

    /**
     * Enable release-time resolution of explicitly declared Agent Package dependencies.
     * The trust policy must consult current operator trust/revocation state, not only the stored verification receipt.
     */
    public ReleaseService withAgentPackageDependencyResolution(InstalledAgentStore installedAgents,
            AgentPackageArtifactCatalog artifacts,
            AgentPackageReleaseDependencyResolver.PackageTrustPolicy trustPolicy) {
        this.installedAgents = java.util.Objects.requireNonNull(installedAgents, "installedAgents");
        this.agentPackageArtifacts = java.util.Objects.requireNonNull(artifacts, "artifacts");
        this.packageTrustPolicy = java.util.Objects.requireNonNull(trustPolicy, "trustPolicy");
        return this;
    }

    /** Persist immutable release metadata and package retention references when a durable store is configured. */
    public ReleaseService withReleaseRecordStore(ReleaseRecordStore releaseRecords) {
        this.releaseRecords = java.util.Objects.requireNonNull(releaseRecords, "releaseRecords");
        return this;
    }

    /** Enable immutable content-addressed archive storage for later authorized downloads. */
    public ReleaseService withReleaseArchiveStore(ReleaseArchiveStore releaseArchives) {
        this.releaseArchives = java.util.Objects.requireNonNull(releaseArchives, "releaseArchives");
        return this;
    }

    public Plan plan(Principal p, String projectId, Map<String, Object> options) {
        return build(p, projectId, options, false).plan();
    }

    public Release release(Principal p, String projectId, Map<String, Object> options) {
        return build(p, projectId, options, true);
    }


    /** Tenant/project-scoped release history; requires project read access. */
    public List<ReleaseRecordStatus> history(Principal p, String projectId, int limit) {
        api.getProject(p, projectId);
        if (limit < 1 || limit > 500) throw ApiException.badRequest("limit must be between 1 and 500");
        if (releaseRecords == null) throw new ApiException(ApiException.Code.UNAVAILABLE, "Release history is not configured");
        return releaseRecords.list(p.tenantId(), projectId, limit);
    }


    /** Download a non-retired release archive after project-scoped read authorization. */
    public ReleaseDownload download(Principal p, String projectId, String releaseId) {
        api.getProject(p, projectId);
        if (releaseRecords == null || releaseArchives == null) {
            throw new ApiException(ApiException.Code.UNAVAILABLE, "Release archive download is not configured");
        }
        ReleaseRecordStatus status = releaseRecords.status(p.tenantId(), projectId, releaseId)
                .orElseThrow(() -> ApiException.notFound("Release '" + releaseId + "'"));
        if (status.retired()) throw ApiException.notFound("Release archive is unavailable");
        ReleaseRecord record = status.record();
        byte[] zip = releaseArchives.get(record.zipSha256())
                .orElseThrow(() -> ApiException.notFound("Release archive is unavailable"));
        String actual = WorkspaceBundle.sha256Hex(zip);
        if (!record.zipSha256().equals(actual)) {
            throw new IllegalStateException("Stored release archive failed its recorded SHA-256 check");
        }
        return new ReleaseDownload(zip, record.artifactId() + "-" + record.version() + ".zip",
                record.zipSha256(), record.releaseId(), record.publicSignature(), record.signingKeyId());
    }

    /** Permanently retires one release; metadata remains visible and only that release's references are released. */
    public ReleaseRecordStatus retire(Principal p, String projectId, String releaseId) {
        api.getProject(p, projectId);
        if (!p.can(Permission.DEFINITION_WRITE, projectId)) throw ApiException.forbidden(Permission.DEFINITION_WRITE);
        if (releaseRecords == null) throw new ApiException(ApiException.Code.UNAVAILABLE, "Release history is not configured");
        return releaseRecords.retire(p.tenantId(), projectId, releaseId, p.userId(), java.time.Instant.now())
                .orElseThrow(() -> ApiException.notFound("Release '" + releaseId + "'"));
    }

    @SuppressWarnings("unchecked")
    private Release build(Principal p, String projectId, Map<String, Object> options, boolean persist) {
        Project project = api.getProject(p, projectId);
        Map<String, Object> bundle = workspace.export(p, projectId, true, true);
        resolveAgentPackageDependencies(p, projectId, bundle);
        ReleaseOptions o;
        try {
            o = ReleaseOptions.of(options, defaultArtifact(project.name()), wayangVersion);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        try {
            Profile profile = Profile.parse(o.profile());
            ComponentRegistry components = ComponentRegistry.standard(profile, Extensions.load(profile));
            DefinitionRequirementExtractorRegistry profileExtractors = requirementExtractors.forProfileFeatures(
                    profile.features().stream().map(feature -> feature.name().toLowerCase(Locale.ROOT))
                            .collect(java.util.stream.Collectors.toUnmodifiableSet()));
            ReleaseProvenanceResolver.resolve(bundle, api, capabilityPacks, nodeDescriptors, engineAdapters, components, profileExtractors);
            workspace.refreshIntegrity(bundle);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Release extension provenance resolution failed: " + e.getMessage());
        }
        Publisher.Project gen;
        try {
            gen = Publisher.generate(Json.write(bundle), o);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        Map<String, Object> req = bundle.get("requires") instanceof Map<?, ?> r ? (Map<String, Object>) r : Map.of();
        List<String> cfg = req.get("config") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
        Object integrity = bundle.get("integrity") instanceof Map<?, ?> i ? i.get("sha256") : null;
        byte[] graphBytes = gen.files().get("src/main/resources/wayang/project-dependency-graph.json");
        Map<String, Object> dependencyGraph = graphBytes == null ? Map.of()
                : object(Json.read(new String(graphBytes, java.nio.charset.StandardCharsets.UTF_8)));
        byte[] manifestBytes = gen.files().get("src/main/resources/wayang/release-manifest.json");
        Map<String, Object> releaseManifest = manifestBytes == null ? Map.of()
                : object(Json.read(new String(manifestBytes, java.nio.charset.StandardCharsets.UTF_8)));
        Map<String, Object> agentDelegation = releaseManifest.get("agentDelegation") instanceof Map<?, ?> assessment
                ? (Map<String, Object>) assessment : Map.of();
        Plan plan = new Plan(integrity == null ? "" : String.valueOf(integrity), gen.processes(), gen.components(), gen.connectors(), gen.usesAgents(),
                gen.requiredSecrets(), cfg, gen.files().keySet().stream().sorted().toList(), gen.notes(), o.target().name(), o.artifactId(), o.version(),
                dependencyGraph, agentDelegation);
        byte[] zip = Publisher.zip(gen);
        String zipSha256 = WorkspaceBundle.sha256Hex(zip);
        String releaseId = java.util.UUID.randomUUID().toString();
        String publicSignature = signer == null ? null : signer.sign(zip);
        String keyId = signer == null ? null : signer.keyId();
        Release release = new Release(plan, zip, o.artifactId() + "-" + o.version() + ".zip", zipSha256,
                workspace.signRelease(zip), publicSignature, keyId, releaseId);
        if (persist && releaseRecords != null) {
            // Blob publication precedes the metadata transaction. A failed DB commit may leave an unreferenced immutable blob;
            // it is safe and deliberately not deleted here because archive GC is a separate ownership-aware operation.
            if (releaseArchives != null) releaseArchives.put(zipSha256, zip);
            String mavenLockSha256 = lockDigest(gen.files().get("src/main/resources/wayang/artifact-lock.json"));
            ReleaseLock packageLock = packageLock(bundle);
            String packageLockSha256 = packageLock == null ? null : packageLock.sha256();
            ReleaseRecord record = new ReleaseRecord(p.tenantId(), projectId, releaseId, o.artifactId(), o.version(),
                    plan.bundleSha256(), zipSha256, packageLockSha256, mavenLockSha256,
                    publicSignature == null ? null : "Ed25519", keyId, publicSignature, p.userId(), java.time.Instant.now());
            releaseRecords.save(record, packageArtifacts(packageLock));
        }
        return release;
    }


    private static String lockDigest(byte[] lockBytes) {
        if (lockBytes == null) throw new IllegalStateException("Generated release is missing its Maven artifact lock");
        Object parsed = Json.read(new String(lockBytes, java.nio.charset.StandardCharsets.UTF_8));
        if (!(parsed instanceof Map<?, ?> document) || !(document.get("sha256") instanceof String digest)
                || !digest.matches("[0-9a-f]{64}")) {
            throw new IllegalStateException("Generated Maven artifact lock has no valid SHA-256 digest");
        }
        return digest;
    }

    private static ReleaseLock packageLock(Map<String, Object> bundle) {
        Object raw = bundle.get("agentPackageLock");
        if (raw == null) return null;
        if (!(raw instanceof Map<?, ?> document)) {
            throw new IllegalStateException("Workspace Agent Package lock is malformed");
        }
        return ReleaseLock.fromDocument(document);
    }

    private static List<AgentPackageArtifactCatalog.ArtifactReference> packageArtifacts(ReleaseLock lock) {
        if (lock == null) return List.of();
        return lock.entries().stream().map(entry -> new AgentPackageArtifactCatalog.ArtifactReference(
                entry.packageId(), entry.version(), entry.artifactSha256())).distinct().toList();
    }

    @SuppressWarnings("unchecked")
    private void resolveAgentPackageDependencies(Principal principal, String projectId, Map<String, Object> bundle) {
        List<?> definitions = bundle.get("definitions") instanceof List<?> list ? list : List.of();
        List<AgentPackageDependencyDeclaration> declarations = new java.util.ArrayList<>();
        for (Object raw : definitions) {
            if (!(raw instanceof Map<?, ?> definition)
                    || !(definition.get("document") instanceof Map<?, ?> rawDocument)) {
                continue;
            }
            Map<String, Object> document = (Map<String, Object>) rawDocument;
            List<AgentPackageDependencyDeclaration> local;
            try {
                local = AgentPackageDependencyDeclaration.fromDefinition(document);
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Invalid Agent Package dependency declaration: " + e.getMessage());
            }
            String kind = String.valueOf(definition.get("kind") == null ? "definition" : definition.get("kind")).toLowerCase(Locale.ROOT);
            String id = String.valueOf(definition.get("id") == null ? "unknown" : definition.get("id"));
            for (AgentPackageDependencyDeclaration dependency : local) {
                // Aliases are scoped to their definition; qualify them in the release lock to avoid cross-definition collisions.
                declarations.add(new AgentPackageDependencyDeclaration(
                        kind + ":" + id + "/" + dependency.alias(), dependency.installationId(),
                        dependency.packageId(), dependency.versionRange(), dependency.interfaceId()));
            }
        }
        if (declarations.isEmpty()) return;
        if (installedAgents == null || agentPackageArtifacts == null || packageTrustPolicy == null) {
            throw ApiException.badRequest("This Wayang instance is not configured to resolve Agent Package dependencies for releases");
        }
        try {
            List<InstalledAgent> installed = installedAgents.list(principal.tenantId(), projectId);
            AgentPackageReleaseDependencyResolver resolver = new AgentPackageReleaseDependencyResolver(packageTrustPolicy);
            AgentPackageReleaseDependencyResolver.ReleaseLock lock = resolver.resolve(
                    principal.tenantId(), projectId, declarations, installed, agentPackageArtifacts);
            bundle.put("agentPackageLock", lock.toDocument());
            workspace.refreshIntegrity(bundle);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Agent Package release dependency resolution failed: " + e.getMessage());
        }
    }

    private static Map<String, Object> object(Object value) {
        if (!(value instanceof Map<?, ?> map)) return Map.of();
        java.util.LinkedHashMap<String, Object> result = new java.util.LinkedHashMap<>();
        map.forEach((key, nested) -> result.put(String.valueOf(key), nested));
        return Map.copyOf(result);
    }

    static String defaultArtifact(String projectName) {
        String a = projectName == null ? "" : projectName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (a.length() > 60) {
            a = a.substring(0, 60).replaceAll("-+$", "");
        }
        return a.isEmpty() ? "release" : a;
    }
}
