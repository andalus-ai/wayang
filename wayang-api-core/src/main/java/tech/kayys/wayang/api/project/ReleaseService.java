package tech.kayys.wayang.api.project;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.WayangApi;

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
            Map<String, Object> dependencyGraph) {
    }

    /** @param sha256 of the archive; @param signature HMAC proving it came from a server holding the signing key, null without one */
    public record Release(Plan plan, byte[] zip, String filename, String sha256, String signature, String publicSignature, String keyId) {
    }

    private final WorkspaceService workspace;
    private final WayangApi api;
    private final String wayangVersion;
    private volatile ReleaseSigner signer; // optional public-key signer

    public ReleaseService(WorkspaceService workspace, WayangApi api, String wayangVersion) {
        this.workspace = workspace;
        this.api = api;
        this.wayangVersion = wayangVersion;
    }

    /** Also sign every archive with an Ed25519 key anyone can verify with the public key. */
    public ReleaseService withSigner(ReleaseSigner signer) {
        this.signer = signer;
        return this;
    }

    public Plan plan(Principal p, String projectId, Map<String, Object> options) {
        return build(p, projectId, options).plan();
    }

    public Release release(Principal p, String projectId, Map<String, Object> options) {
        return build(p, projectId, options);
    }

    @SuppressWarnings("unchecked")
    private Release build(Principal p, String projectId, Map<String, Object> options) {
        Project project = api.getProject(p, projectId);
        Map<String, Object> bundle = workspace.export(p, projectId, true, true);
        ReleaseOptions o;
        try {
            o = ReleaseOptions.of(options, defaultArtifact(project.name()), wayangVersion);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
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
        Plan plan = new Plan(integrity == null ? "" : String.valueOf(integrity), gen.processes(), gen.components(), gen.connectors(), gen.usesAgents(),
                gen.requiredSecrets(), cfg, gen.files().keySet().stream().sorted().toList(), gen.notes(), o.target().name(), o.artifactId(), o.version(),
                dependencyGraph);
        byte[] zip = Publisher.zip(gen);
        return new Release(plan, zip, o.artifactId() + "-" + o.version() + ".zip", WorkspaceBundle.sha256Hex(zip), workspace.signRelease(zip),
                signer == null ? null : signer.sign(zip), signer == null ? null : signer.keyId());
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
