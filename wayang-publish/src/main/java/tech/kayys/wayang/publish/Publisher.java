package tech.kayys.wayang.publish;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import tech.kayys.wayang.agent.SubAgentGraph;
import tech.kayys.wayang.connectors.Connectors;
import tech.kayys.wayang.embed.ReleaseBundle;
import tech.kayys.wayang.embed.ReleaseSecrets;
import tech.kayys.wayang.runtime.json.Json;
import tech.kayys.wayang.runtime.Extensions;

/**
 * Turns a published workspace bundle into the source of a release: a Maven project that depends only on what the workflows use
 * (the embedded runtime, plus the connector library only when a workflow calls a connector), carries the bundle as a resource,
 * and has a small generated {@code App} (command line, or HTTP service) plus a Dockerfile and a list of the secrets and settings
 * it needs. Pure and deterministic: the same bundle and options give byte-identical output, so a release is reproducible.
 *
 * <p>The bundle must come from an export of <em>published</em> versions (see {@link ReleaseBundle#parse}); this class does not
 * re-verify its integrity, the caller that produced it did.
 */
public final class Publisher {

    /** The generated project: path to bytes, and what was found while analysing the bundle. */
    public record Project(Map<String, byte[]> files, List<String> processes, List<String> components, List<String> connectors, boolean usesAgents, List<String> requiredSecrets,
            List<String> notes) {
    }

    private Publisher() {
    }

    /** @throws IllegalArgumentException when the bundle cannot be released (not published, unknown connector, no process, ...) */
    public static Project generate(String bundleJson, ReleaseOptions o) {
        ReleaseBundle bundle = ReleaseBundle.parse(bundleJson);
        List<String> processes = new ArrayList<>();
        Set<String> used = new TreeSet<>();
        boolean agents = false;
        for (ReleaseBundle.Definition d : bundle.definitions()) {
            if (d.kind().equals("PROCESS")) {
                processes.add(d.id());
                collectConnectors(d.document().get("elements"), used);
                if (d.document().get("elements") instanceof List<?> els) {
                    for (Object e : els) {
                        if (e instanceof Map<?, ?> m && "AGENT_TASK".equalsIgnoreCase(String.valueOf(m.get("type")))) {
                            agents = true;
                        }
                    }
                }
            }
        }
        boolean agentOnly = processes.isEmpty() && bundle.definitions().stream().anyMatch(d -> d.kind().equals("AGENT"));
        if (agentOnly) {
            agents = true; // an agent released on its own: POST /v1/agents/{id}/chat, no workflow around it
            if (o.target() == ReleaseOptions.Target.GAMELAN) {
                throw new IllegalArgumentException("An agent-only release runs as a STANDALONE or SERVICE target; the Gamelan target needs a process");
            }
        }
        if (processes.isEmpty() && !agentOnly) {
            throw new IllegalArgumentException("The bundle has no process (or agent) to release");
        }
        tech.kayys.wayang.runtime.Profile profile = tech.kayys.wayang.runtime.Profile.parse(o.profile());
        for (var plan : profile == tech.kayys.wayang.runtime.Profile.FULL ? List.<tech.kayys.wayang.bpmn.ExecutionPlan>of()
                : new tech.kayys.wayang.embed.ReleaseDefinitions(bundle).plans().values()) {
            List<String> bad = profile.violations(plan);
            if (!bad.isEmpty()) {
                throw new IllegalArgumentException("Process '" + plan.processId() + "' does not fit the '" + profile + "' profile: "
                        + String.join("; ", bad));
            }
        }
        Extensions extensions = Extensions.load(profile);
        Set<String> known = Connectors.defaults(new tech.kayys.wayang.connectors.UrlGuard(false, Set.of()), extensions).keySet();
        addAgentToolConnectors(bundle, used, known);
        used.remove(tech.kayys.wayang.embed.AgentActions.NAME); // built in: it only needs the other connectors and the secrets
        String subAgents = subAgentNote(bundle, o);
        List<String> unknown = used.stream().filter(c -> !known.contains(c)).toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("These connectors are not available in a release: " + unknown);
        }
        ComponentLockfile.Result componentLock = ComponentLockfile.create(bundle, profile, extensions, used);
        ProjectDependencyGraph.Result dependencyGraph = ProjectDependencyGraph.create(bundle, componentLock.json(), used);
        ProjectDependencyGraph.validateRequiredReferences(dependencyGraph);
        Set<String> pollSources = new TreeSet<>();
        Set<String> providers = new TreeSet<>();
        for (ReleaseBundle.Trigger t : bundle.triggers()) {
            if (t.schedule()) {
                continue; // runs by the clock: no poller, no provider, no connector
            }
            if (t.webhook()) {
                if (t.provider() != null) {
                    providers.add(t.provider());
                }
            } else if (t.config().get("source") instanceof String src) {
                pollSources.add(src);
            } else {
                throw new IllegalArgumentException("Poll trigger " + t.id() + " has no source");
            }
        }
        List<String> unknownTriggers = new ArrayList<>();
        pollSources.stream().filter(x -> !ENDPOINTS_POLL_SOURCES.contains(x) && !KAFKA_POLL_SOURCES.contains(x) && !SFTP_POLL_SOURCES.contains(x) && !FTP_POLL_SOURCES.contains(x) && !AMQP_POLL_SOURCES.contains(x))
                .filter(x -> !Connectors.pollers(new tech.kayys.wayang.connectors.UrlGuard(false, Set.of())).containsKey(x))
                .forEach(x -> unknownTriggers.add("poll source " + x));
        providers.stream().filter(x -> !Connectors.webhookProviders().containsKey(x)).forEach(x -> unknownTriggers.add("webhook provider " + x));
        if (!unknownTriggers.isEmpty()) {
            throw new IllegalArgumentException("These trigger types are not available in a release: " + unknownTriggers);
        }
        boolean multimodal = used.stream().anyMatch(MULTIMODAL_CONNECTORS::contains);
        List<String> additionalPomRoots = new ArrayList<>();
        String knowledge = used.stream().anyMatch(KNOWLEDGE_CONNECTORS::contains)
                ? KNOWLEDGE_DEP + (used.contains("rag-ingest") ? PDF_DEP : "") : "";
        if (used.stream().anyMatch(KNOWLEDGE_CONNECTORS::contains)) {
            additionalPomRoots.add("wayang-knowledge");
            if (used.contains("rag-ingest")) additionalPomRoots.add("wayang-rag-pdf");
        }
        if (used.stream().anyMatch(ENDPOINTS_CONNECTORS::contains) || pollSources.stream().anyMatch(ENDPOINTS_POLL_SOURCES::contains)) {
            knowledge += ENDPOINTS_DEP; // same mechanism: an extension found through ServiceLoader
            additionalPomRoots.add("wayang-endpoints");
        }
        if (used.stream().anyMatch(KAFKA_CONNECTORS::contains) || pollSources.stream().anyMatch(KAFKA_POLL_SOURCES::contains)) {
            knowledge += KAFKA_DEP; // brings kafka-clients; the operator sets the permitted brokers and topic prefixes
            additionalPomRoots.add("wayang-endpoints-kafka");
        }
        if (used.stream().anyMatch(SFTP_CONNECTORS::contains) || pollSources.stream().anyMatch(SFTP_POLL_SOURCES::contains)) {
            knowledge += SFTP_DEP; // brings sshj; the operator sets the permitted servers
            additionalPomRoots.add("wayang-endpoints-sftp");
        }
        if (used.stream().anyMatch(FTP_CONNECTORS::contains) || pollSources.stream().anyMatch(FTP_POLL_SOURCES::contains)) {
            knowledge += FTP_DEP; // brings commons-net; the operator sets the permitted servers and whether plain FTP is allowed
            additionalPomRoots.add("wayang-endpoints-ftp");
        }
        if (used.stream().anyMatch(AMQP_CONNECTORS::contains) || pollSources.stream().anyMatch(AMQP_POLL_SOURCES::contains)) {
            knowledge += AMQP_DEP; // brings amqp-client; the operator sets the permitted brokers and exchange prefixes
            additionalPomRoots.add("wayang-endpoints-amqp");
        }
        if (used.stream().anyMatch(JMS_CONNECTORS::contains)) {
            knowledge += JMS_DEP; // brings the Artemis JMS client; the operator sets the permitted brokers and destination prefixes
            additionalPomRoots.add("wayang-endpoints-jms");
        }
        boolean mcp = used.stream().anyMatch(MCP_CONNECTORS::contains);
        boolean needsConnectors = !used.isEmpty() || !pollSources.isEmpty() || !providers.isEmpty();
        boolean mavenGamelanTarget = o.target() == ReleaseOptions.Target.GAMELAN;
        List<String> pomRoots = new ArrayList<>();
        pomRoots.add(mavenGamelanTarget ? "wayang-gamelan-worker" : "wayang-embed");
        if (needsConnectors) pomRoots.add("wayang-connectors");
        if (multimodal) pomRoots.add("wayang-multimodal");
        if (mcp) pomRoots.add("wayang-mcp");
        pomRoots.addAll(additionalPomRoots);
        ReleaseArtifactLockfile.Result artifactLock = ReleaseArtifactLockfile.create(
                componentLock.componentIds(), o.wayangVersion(), mavenGamelanTarget, pomRoots);
        // Verify the immutable internal coordinate graph before rendering the generated POM.
        ReleaseArtifactResolver.VerifiedLock verifiedArtifactLock = ReleaseArtifactResolver.verify(artifactLock.json());
        List<String> notes = new ArrayList<>();
        List<String> badSecrets = bundle.requiredSecrets().stream().filter(s -> !ReleaseSecrets.supported(s)).toList();
        if (!badSecrets.isEmpty()) {
            throw new IllegalArgumentException("These secrets use a Vault/cloud/file form a release does not support (use plain names, provided "
                    + "as WAYANG_SECRET_<NAME> or a file): " + badSecrets);
        }
        if (agents) {
            notes.add("The workflows use agent tasks: they run through the built-in chat-model loop in Agents.java (model provider/model; key = secret llm.<provider>.api-key; endpoint "
                    + "WAYANG_LLM_<PROVIDER>_URL; tools = the connectors of this release; a tool listed in requireApproval is recorded and only run by the agent-actions step after a person approves). Replace Agents.invoker to use another runtime such as Andalus.");
        }
        if (subAgents != null) {
            notes.add(subAgents);
        }
        if (!bundle.triggers().isEmpty()) {
            notes.add("Triggers run in `serve` only. Webhooks are served at /hooks/<id> (shared-secret ones read the secret trigger.<id>, i.e. WAYANG_SECRET_TRIGGER_<ID>; "
                    + "the old secret shown at creation cannot be reused). Poll cursors are kept in memory unless WAYANG_STATE_DIR is set, so a restart without it re-reads from the start.");
        }
        boolean gamelan = o.target() == ReleaseOptions.Target.GAMELAN;
        if (gamelan) {
            notes.add("Runs are Gamelan's: durable, they survive a restart of this service. Human tasks, timers and message waits are parked in this process, so run one replica "
                    + "when a workflow waits (a restart re-attaches them, but a second pod cannot complete them).");
            notes.add("Set WAYANG_GAMELAN_ENDPOINT (and WAYANG_GAMELAN_API_KEY, WAYANG_GAMELAN_GRPC_HOST/PORT, JWT) for your Gamelan engine, which must accept the tenant 'release'. "
                    + "The workflows are deployed at start as release~<process>; /readyz stays 503 until that worked. This target has no `check`/`run`/`info` commands.");
            notes.add("The generated project needs tech.kayys.wayang:wayang-gamelan-worker and wayang-embed" + (needsConnectors ? " and wayang-connectors" : "") + " version " + o.wayangVersion()
                    + ", and tech.kayys.gamelan:gamelan-sdk-executor-remote and gamelan-sdk-client-remote version " + o.gamelanVersion()
                    + ", from repositories you control. It was never built with Maven here, and never run against a Gamelan server.");
        } else {
            notes.add("Runs live in memory and are lost on restart. For durable, long-running workflows use the GAMELAN target.");
            notes.add("The generated project needs tech.kayys.wayang:wayang-embed" + (needsConnectors ? " and wayang-connectors" : "") + " version " + o.wayangVersion()
                    + " from a repository you control: run `mvn install` in the Wayang repository, or publish them to your registry.");
        }

        List<String> secrets = bundle.requiredSecrets().stream().distinct().sorted().toList();
        Map<String, byte[]> f = new TreeMap<>();
        String pkgPath = o.packageName().replace('.', '/');
        String generatedPom = gamelan
                ? GamelanTemplates.pom(o, bundle, needsConnectors, multimodal, mcp, knowledge)
                : pom(o, bundle, needsConnectors, multimodal, mcp, knowledge);
        // Keep the generated direct Wayang dependencies in lockstep with the publisher's selected roots.
        ReleaseArtifactPomVerifier.verify(generatedPom, verifiedArtifactLock);
        f.put("pom.xml", generatedPom.getBytes(StandardCharsets.UTF_8));
        f.put("src/main/resources/wayang/bundle.json", bundleJson.getBytes(StandardCharsets.UTF_8));
        Map<String, Object> agentPackageLock = agentPackageLock(bundleJson);
        if (!agentPackageLock.isEmpty()) {
            f.put("src/main/resources/wayang/agent-packages.lock.json", Json.write(agentPackageLock).getBytes(StandardCharsets.UTF_8));
        }
        f.put("src/main/resources/wayang/component-lock.json", componentLock.json().getBytes(StandardCharsets.UTF_8));
        f.put("src/main/resources/wayang/project-dependency-graph.json", dependencyGraph.json().getBytes(StandardCharsets.UTF_8));
        f.put("src/main/resources/wayang/artifact-lock.json", artifactLock.json().getBytes(StandardCharsets.UTF_8));
        f.put("scripts/verify-release-dependencies.py", dependencyVerificationScript().getBytes(StandardCharsets.UTF_8));
        f.put("src/main/java/" + pkgPath + "/Wiring.java", wiring(o, used, pollSources, providers).getBytes(StandardCharsets.UTF_8));
        if (gamelan) {
            f.put("src/main/java/" + pkgPath + "/ReleaseWiring.java", GamelanTemplates.wiringBean(o, agents).getBytes(StandardCharsets.UTF_8));
            f.put("src/main/java/" + pkgPath + "/ReleaseApp.java", GamelanTemplates.app(o).getBytes(StandardCharsets.UTF_8));
            f.put("src/main/resources/application.properties", GamelanTemplates.applicationProperties(o).getBytes(StandardCharsets.UTF_8));
        } else {
            f.put("src/main/java/" + pkgPath + "/App.java", app(o, agents).getBytes(StandardCharsets.UTF_8));
        }
        f.put("src/main/java/" + pkgPath + "/Processes.java", processes(o, bundle).getBytes(StandardCharsets.UTF_8));
        if (agents) {
            f.put("src/main/java/" + pkgPath + "/Agents.java", agentsStub(o).getBytes(StandardCharsets.UTF_8));
        }
        f.put("Dockerfile", (gamelan ? GamelanTemplates.dockerfile(o) : dockerfile(o)).getBytes(StandardCharsets.UTF_8));
        f.put(".dockerignore", "target\n.git\n.env\n".getBytes(StandardCharsets.UTF_8));
        f.put(".gitignore", "target/\n.env\n".getBytes(StandardCharsets.UTF_8));
        f.put(".env.example", envExample(o, bundle, secrets).getBytes(StandardCharsets.UTF_8));
        String releaseReadme = readme(o, bundle, processes, componentLock.componentIds(), artifactLock.artifacts(), used, agents, secrets, notes)
                + "\n## Verify the resolved runtime dependencies\n\nRun python3 scripts/verify-release-dependencies.py from the project root. It runs Maven verify, generates target/bom.json from the effective runtime dependency graph, and checks that resolved internal Wayang artifacts match src/main/resources/wayang/artifact-lock.json. The CycloneDX SBOM and verification report are written under target/.\n";
        f.put("README.md", releaseReadme.getBytes(StandardCharsets.UTF_8));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("format", "wayang.release");
        meta.put("target", o.target().name());
        meta.put("project", bundle.name());
        meta.put("bundleSha256", bundle.sha256());
        meta.put("wayangVersion", o.wayangVersion());
        if (gamelan) {
            meta.put("gamelanVersion", o.gamelanVersion());
            meta.put("quarkusVersion", o.quarkusVersion());
        }
        meta.put("processes", processes);
        meta.put("components", componentLock.componentIds());
        meta.put("componentLockSha256", componentLock.sha256());
        meta.put("projectDependencyGraphSha256", dependencyGraph.sha256());
        meta.put("artifacts", artifactLock.artifacts().stream().map(ReleaseArtifactCatalog.Artifact::artifactId).toList());
        meta.put("artifactLockSha256", artifactLock.sha256());
        if (!agentPackageLock.isEmpty()) {
            meta.put("agentPackageLockSha256", agentPackageLock.get("sha256"));
        }
        meta.put("connectors", new ArrayList<>(used));
        meta.put("triggers", bundle.triggers().stream().map(ReleaseBundle.Trigger::id).toList());
        f.put("src/main/resources/wayang/release.json", Json.write(meta).getBytes(StandardCharsets.UTF_8));
        f.put("src/main/resources/wayang/release-manifest.json", releaseManifest(bundle, o, componentLock, dependencyGraph, artifactLock, used, secrets).getBytes(StandardCharsets.UTF_8));
        if (o.target() == ReleaseOptions.Target.SERVICE) {
            f.put("deploy/kubernetes.yaml", kubernetes(o, secrets).getBytes(StandardCharsets.UTF_8));
        } else if (gamelan) {
            f.put("deploy/kubernetes.yaml", GamelanTemplates.kubernetes(o, secrets).getBytes(StandardCharsets.UTF_8));
        }
        return new Project(f, List.copyOf(processes), componentLock.componentIds(), List.copyOf(used), agents, secrets, List.copyOf(notes));
    }


    @SuppressWarnings("unchecked")
    private static Map<String, Object> agentPackageLock(String bundleJson) {
        Object parsed = Json.read(bundleJson);
        if (!(parsed instanceof Map<?, ?> bundle) || bundle.get("agentPackageLock") == null) return Map.of();
        if (!(bundle.get("agentPackageLock") instanceof Map<?, ?> raw)) {
            throw new IllegalArgumentException("agentPackageLock must be an object");
        }
        Map<String, Object> lock = new java.util.TreeMap<>();
        raw.forEach((key, value) -> {
            if (!(key instanceof String name)) throw new IllegalArgumentException("Agent Package lock has a non-string key");
            lock.put(name, value);
        });
        return new java.util.TreeMap<>(
                tech.kayys.wayang.agent.AgentPackageReleaseDependencyResolver.ReleaseLock.fromDocument(lock).toDocument());
    }

    /**
     * Canonical source-to-runtime provenance record. It intentionally records only
     * inputs that the current workspace and compiler contracts can prove; missing
     * capability-pack and node-descriptor versions are called out, never guessed.
     */
    private static String releaseManifest(ReleaseBundle bundle, ReleaseOptions options,
            ComponentLockfile.Result componentLock, ProjectDependencyGraph.Result dependencyGraph,
            ReleaseArtifactLockfile.Result artifactLock, Set<String> connectors, List<String> secretRefs) {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("format", "wayang.release-manifest");
        manifest.put("formatVersion", 1);
        manifest.put("source", Map.of(
                "workspaceFormat", "wayang.workspace",
                "workspaceSha256", bundle.sha256(),
                "projectName", bundle.name(),
                "definitions", bundle.definitions().stream()
                        .sorted(java.util.Comparator.comparing(ReleaseBundle.Definition::kind)
                                .thenComparing(ReleaseBundle.Definition::id))
                        .map(d -> Map.of("kind", d.kind(), "id", d.id(), "publishedVersion", d.version()))
                        .toList()));
        manifest.put("deployment", Map.of(
                "target", options.target().name(),
                "wayangVersion", options.wayangVersion(),
                "runtimeArtifacts", artifactLock.artifacts().stream()
                        .map(a -> Map.of("groupId", ReleaseArtifactCatalog.GROUP_ID,
                                "artifactId", a.artifactId(), "version", a.version()))
                        .toList()));
        manifest.put("resolvedComponents", componentLock.componentIds().stream().sorted().toList());
        manifest.put("connectors", connectors.stream().sorted().toList());
        manifest.put("requiredSecretRefs", secretRefs.stream().distinct().sorted().toList());
        manifest.put("locks", Map.of(
                "componentLockSha256", componentLock.sha256(),
                "projectDependencyGraphSha256", dependencyGraph.sha256(),
                "artifactLockSha256", artifactLock.sha256()));
        manifest.put("unresolvedContractInputs", Map.of(
                "capabilityPackVersions", "not-carried-by-wayang.workspace/v1",
                "nodeDescriptorVersions", "not-carried-by-wayang.workspace/v1",
                "tenantAndProjectIds", "not-carried-by-wayang.workspace/v1",
                "binaryArtifactDigests", "provided separately by signed wayang.artifact-digests manifest"));
        String digest = sha256(Json.write(canonicalManifest(manifest)));
        manifest.put("sha256", digest);
        return Json.write(canonicalManifest(manifest));
    }

    private static Object canonicalManifest(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, nested) -> sorted.put(String.valueOf(key), canonicalManifest(nested)));
            return sorted;
        }
        if (value instanceof List<?> list) return list.stream().map(Publisher::canonicalManifest).toList();
        return value;
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    /** Build-time Maven/CycloneDX verification for the generated effective runtime graph. */
    static String dependencyVerificationScript() {
        return """
                #!/usr/bin/env python3
                \"\"\"Build the release, then reconcile its effective runtime SBOM with artifact-lock.json.\"\"\"
                import hashlib
                import json
                import subprocess
                import sys
                from pathlib import Path

                ROOT = Path(__file__).resolve().parents[1]
                LOCK = ROOT / "src/main/resources/wayang/artifact-lock.json"
                BOM = ROOT / "target/bom.json"
                REPORT = ROOT / "target/release-dependency-verification.json"
                WAYANG_GROUP = "tech.kayys.wayang"

                def coordinate(item):
                    return (str(item.get("groupId", item.get("group", ""))),
                            str(item.get("artifactId", item.get("name", ""))),
                            str(item.get("version", "")))

                def main():
                    command = ["mvn", "-B", "-DskipTests", "verify"]
                    print("+ " + " ".join(command), flush=True)
                    result = subprocess.run(command, cwd=ROOT, check=False)
                    if result.returncode:
                        print("Maven verify failed; dependency comparison was not performed.", file=sys.stderr)
                        return result.returncode

                    if not LOCK.is_file():
                        print(f"Missing artifact lock: {LOCK}", file=sys.stderr)
                        return 2
                    if not BOM.is_file():
                        print(f"Missing CycloneDX SBOM: {BOM}; check the CycloneDX Maven plugin execution.", file=sys.stderr)
                        return 2

                    lock = json.loads(LOCK.read_text(encoding="utf-8"))
                    bom_bytes = BOM.read_bytes()
                    bom = json.loads(bom_bytes)
                    if bom.get("bomFormat") != "CycloneDX":
                        print("Maven output is not a CycloneDX BOM.", file=sys.stderr)
                        return 2

                    lock_artifacts = lock.get("artifacts", [])
                    bom_components = bom.get("components", [])
                    expected = {coordinate(item) for item in lock_artifacts}
                    actual = {coordinate(item) for item in bom_components
                              if coordinate(item)[0] == WAYANG_GROUP}
                    missing = sorted(expected - actual)
                    unexpected = sorted(actual - expected)

                    refs = {item.get("bom-ref"): coordinate(item) for item in bom_components if item.get("bom-ref")}
                    expected_edges = set()
                    for item in lock_artifacts:
                        source = coordinate(item)
                        for dependency in item.get("dependencies", []):
                            target = coordinate(dependency)
                            if target[0] == WAYANG_GROUP:
                                expected_edges.add(source + target)
                    actual_edges = set()
                    for dependency in bom.get("dependencies", []):
                        source = refs.get(dependency.get("ref"))
                        if not source or source[0] != WAYANG_GROUP:
                            continue
                        for target_ref in dependency.get("dependsOn", []):
                            target = refs.get(target_ref)
                            if target and target[0] == WAYANG_GROUP:
                                actual_edges.add(source + target)
                    missing_edges = sorted(expected_edges - actual_edges)
                    unexpected_edges = sorted(actual_edges - expected_edges)
                    external_count = sum(1 for item in bom_components
                                         if coordinate(item)[0] != WAYANG_GROUP)
                    report = {
                        "format": "wayang.release-dependency-verification",
                        "formatVersion": 1,
                        "status": "verified" if not (missing or unexpected or missing_edges or unexpected_edges) else "mismatch",
                        "artifactLockSha256": lock.get("sha256"),
                        "sbom": "bom.json",
                        "sbomSha256": hashlib.sha256(bom_bytes).hexdigest(),
                        "sbomSpecVersion": bom.get("specVersion"),
                        "resolvedComponentCount": len(bom_components),
                        "resolvedExternalComponentCount": external_count,
                        "expectedInternalWayangArtifactCount": len(expected),
                        "resolvedInternalWayangArtifactCount": len(actual),
                        "expectedInternalDependencyEdgeCount": len(expected_edges),
                        "resolvedInternalDependencyEdgeCount": len(actual_edges),
                        "missingInternalWayangArtifacts": [":".join(c) for c in missing],
                        "unexpectedInternalWayangArtifacts": [":".join(c) for c in unexpected],
                        "missingInternalDependencyEdges": [":".join(edge) for edge in missing_edges],
                        "unexpectedInternalDependencyEdges": [":".join(edge) for edge in unexpected_edges],
                    }
                    REPORT.parent.mkdir(parents=True, exist_ok=True)
                    REPORT.write_text(json.dumps(report, indent=2, sort_keys=True) + "\\n", encoding="utf-8")
                    print(json.dumps(report, indent=2, sort_keys=True))
                    if missing or unexpected or missing_edges or unexpected_edges:
                        print("Effective Maven dependencies do not match artifact-lock.json.", file=sys.stderr)
                        return 1
                    print(f"Verified effective runtime dependency graph. SBOM: {BOM}")
                    print(f"Verification report: {REPORT}")
                    return 0

                if __name__ == "__main__":
                    raise SystemExit(main())
                """;
    }

    /** A deterministic zip (sorted, fixed timestamps) of the project. */
    public static byte[] zip(Project p) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : new TreeMap<>(p.files()).entrySet()) {
                ZipEntry ze = new ZipEntry(e.getKey());
                ze.setTimeLocal(java.time.LocalDateTime.of(1980, 1, 1, 0, 0)); // the zip epoch, not tied to any time zone: the same bundle gives the same bytes anywhere
                z.putNextEntry(ze);
                z.write(e.getValue());
                z.closeEntry();
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ analysis

    private static void collectConnectors(Object o, Set<String> into) {
        if (o instanceof Map<?, ?> m) {
            m.forEach((k, v) -> {
                if ("connector".equals(k) && v instanceof String s) {
                    into.add(s);
                } else {
                    collectConnectors(v, into);
                }
            });
        } else if (o instanceof List<?> l) {
            l.forEach(x -> collectConnectors(x, into));
        }
    }

    // ------------------------------------------------------------------ templates

    private static String pom(ReleaseOptions o, ReleaseBundle b, boolean connectors, boolean multimodal, boolean mcp, String knowledge) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>%1$s</groupId>
                    <artifactId>%2$s</artifactId>
                    <version>%3$s</version>
                    <name>%4$s</name>
                    <description>Generated by Wayang from a published workspace bundle. Do not edit the bundle by hand: change the workflow in Wayang and release again.</description>
                    <properties>
                        <maven.compiler.release>21</maven.compiler.release>
                        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
                        <wayang.version>%5$s</wayang.version>
                    </properties>
                    <dependencies>
                        <dependency>
                            <groupId>tech.kayys.wayang</groupId>
                            <artifactId>wayang-embed</artifactId>
                            <version>${wayang.version}</version>
                        </dependency>
                %6$s    </dependencies>
                    <build>
                        <finalName>app</finalName>
                        <plugins>
                            <plugin>
                                <groupId>org.apache.maven.plugins</groupId>
                                <artifactId>maven-compiler-plugin</artifactId>
                                <version>3.13.0</version>
                            </plugin>
                            <plugin>
                                <groupId>org.apache.maven.plugins</groupId>
                                <artifactId>maven-dependency-plugin</artifactId>
                                <version>3.6.1</version>
                                <executions>
                                    <execution>
                                        <id>copy-libs</id>
                                        <phase>package</phase>
                                        <goals><goal>copy-dependencies</goal></goals>
                                        <configuration>
                                            <outputDirectory>${project.build.directory}/lib</outputDirectory>
                                            <includeScope>runtime</includeScope>
                                        </configuration>
                                    </execution>
                                </executions>
                            </plugin>
                            <plugin>
                                <groupId>org.cyclonedx</groupId>
                                <artifactId>cyclonedx-maven-plugin</artifactId>
                                <version>2.9.1</version>
                                <executions>
                                    <execution>
                                        <id>generate-runtime-sbom</id>
                                        <phase>verify</phase>
                                        <goals><goal>makeBom</goal></goals>
                                        <configuration>
                                            <outputFormat>json</outputFormat>
                                            <outputName>bom</outputName>
                                            <schemaVersion>1.6</schemaVersion>
                                            <includeCompileScope>true</includeCompileScope>
                                            <includeRuntimeScope>true</includeRuntimeScope>
                                            <includeProvidedScope>false</includeProvidedScope>
                                            <includeSystemScope>false</includeSystemScope>
                                            <includeTestScope>false</includeTestScope>
                                        </configuration>
                                    </execution>
                                </executions>
                            </plugin>
                            <plugin>
                                <groupId>org.apache.maven.plugins</groupId>
                                <artifactId>maven-jar-plugin</artifactId>
                                <version>3.4.1</version>
                                <configuration>
                                    <archive>
                                        <manifest>
                                            <mainClass>%7$s.App</mainClass>
                                            <addClasspath>true</addClasspath>
                                            <classpathPrefix>lib/</classpathPrefix>
                                        </manifest>
                                    </archive>
                                </configuration>
                            </plugin>
                        </plugins>
                    </build>
                </project>
                """.formatted(xml(o.groupId()), xml(o.artifactId()), xml(o.version()), xml(safe(b.name())), xml(o.wayangVersion()),
                (connectors ? CONNECTORS_DEP : "") + (multimodal ? MULTIMODAL_DEP : "") + (mcp ? MCP_DEP : "") + knowledge, o.packageName());
    }

    static final String CONNECTORS_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-connectors</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Needed only when a connector of the multimodal extension is used; the runtime finds the extension through ServiceLoader. */
    static final String MULTIMODAL_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-multimodal</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Needed only when a knowledge or file-storage connector ({@code rag-ingest}, {@code rag-search}, {@code file-put}...) is used; the runtime finds the extension through ServiceLoader. */
    static final String KNOWLEDGE_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-knowledge</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Added with rag-ingest so PDFs can be ingested; it brings Apache PDFBox into the release. */
    static final String PDF_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-rag-pdf</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Needed only when a file endpoint connector ({@code fs-read}, {@code fs-write}...) is used; the operator sets {@code WAYANG_ENDPOINTS_FS_ROOT}. */
    static final String ENDPOINTS_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-endpoints</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Needed only for the {@code kafka-publish} connector or a {@code kafka} trigger; its own module because it needs kafka-clients. */
    static final String KAFKA_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-endpoints-kafka</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Needed only for an {@code sftp-*} connector or an {@code sftp} trigger; its own module because it needs an SSH library. */
    static final String SFTP_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-endpoints-sftp</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Needed only for the {@code amqp-publish} connector; its own module because it needs the RabbitMQ client. */
    static final String AMQP_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-endpoints-amqp</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Needed only for an {@code ftp-*} connector or an {@code ftp} trigger; its own module because it needs commons-net. */
    static final String FTP_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-endpoints-ftp</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    /** Needed only for the {@code jms-send} connector; its own module because it needs the Artemis JMS client. */
    static final String JMS_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-endpoints-jms</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    static final Set<String> JMS_CONNECTORS = Set.of("jms-send");
    static final Set<String> FTP_POLL_SOURCES = Set.of("ftp");
    static final Set<String> FTP_CONNECTORS = Set.of("ftp-list", "ftp-read", "ftp-write", "ftp-delete");
    static final Set<String> AMQP_POLL_SOURCES = Set.of("amqp-stream");
    static final Set<String> AMQP_CONNECTORS = Set.of("amqp-publish");
    static final Set<String> SFTP_POLL_SOURCES = Set.of("sftp");
    static final Set<String> SFTP_CONNECTORS = Set.of("sftp-list", "sftp-read", "sftp-write", "sftp-delete");
    static final Set<String> KAFKA_POLL_SOURCES = Set.of("kafka");
    static final Set<String> KAFKA_CONNECTORS = Set.of("kafka-publish");
    /** Trigger sources served by the endpoints extension (found through ServiceLoader, like its connectors). */
    static final Set<String> ENDPOINTS_POLL_SOURCES = Set.of("fs", "jdbc");
    static final Set<String> ENDPOINTS_CONNECTORS = Set.of("sql", "camel", "fs-read", "fs-write", "fs-list", "fs-move", "fs-delete");
    static final Set<String> KNOWLEDGE_CONNECTORS = Set.of("rag-ingest", "rag-search", "rag-forget", "rag-list", "file-put", "file-fetch", "file-get", "file-list", "file-delete", "file-purge");
    /** Needed only when the {@code openapi} connector is used; the runtime finds the extension through ServiceLoader. */
    static final String MCP_DEP = """
                                <dependency>
                                    <groupId>tech.kayys.wayang</groupId>
                                    <artifactId>wayang-mcp</artifactId>
                                    <version>${wayang.version}</version>
                                </dependency>
                        """;
    static final Set<String> MCP_CONNECTORS = Set.of("openapi");
    static final Set<String> MULTIMODAL_CONNECTORS = Set.of("image-generate", "comfyui", "transcribe", "speak", "describe");

    /** The connectors, poll sources and webhook providers this release uses, built from the environment. Shared by every target. */
    private static String wiring(ReleaseOptions o, Set<String> used, Set<String> pollSources, Set<String> providers) {
        boolean net = !used.isEmpty() || !pollSources.isEmpty();
        boolean conn = net || !providers.isEmpty();
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(o.packageName()).append(";\n\n");
        sb.append("import java.util.HashSet;\nimport java.util.LinkedHashMap;\nimport java.util.Map;\nimport java.util.Set;\nimport java.util.function.Function;\n\n");
        if (conn) {
            sb.append("import tech.kayys.wayang.connectors.Connectors;\n");
        }
        if (!pollSources.isEmpty()) {
            sb.append("import tech.kayys.wayang.connectors.UrlGuard;\nimport tech.kayys.wayang.runtime.Extensions;\nimport tech.kayys.wayang.runtime.Profile;\n");
        }
        sb.append("import tech.kayys.wayang.runtime.Poller;\nimport tech.kayys.wayang.runtime.ServiceHandler;\nimport tech.kayys.wayang.runtime.WebhookProvider;\n\n");
        sb.append("/** Generated by Wayang. Only the connectors, poll sources and webhook providers this release uses are wired. */\n");
        sb.append("final class Wiring {\n\n    private Wiring() {\n    }\n\n");
        if (net) {
            sb.append("""
                        private static boolean allowPrivate(Function<String, String> env) {
                            return "true".equalsIgnoreCase(env.apply("WAYANG_CONNECTORS_ALLOW_PRIVATE"));
                        }

                        private static Set<String> hosts(Function<String, String> env) {
                            Set<String> hosts = new HashSet<>();
                            String allowed = env.apply("WAYANG_CONNECTORS_ALLOWED_HOSTS");
                            if (allowed != null) {
                                for (String h : allowed.split(",")) {
                                    if (!h.isBlank()) {
                                        hosts.add(h.strip());
                                    }
                                }
                            }
                            return hosts;
                        }

                    """);
        }
        if (used.isEmpty()) {
            sb.append("    static Map<String, ServiceHandler.Connector> connectors(Function<String, String> env) {\n        return Map.of();\n    }\n\n");
        } else {
            sb.append("""
                        static Map<String, ServiceHandler.Connector> connectors(Function<String, String> env) {
                            Map<String, ServiceHandler.Connector> connectors = new LinkedHashMap<>();
                            Connectors.defaults(allowPrivate(env), hosts(env)).forEach((name, c) -> {
                                if (Processes.CONNECTORS.contains(name)) {
                                    connectors.put(name, c); // only the connectors the workflows call
                                }
                            });
                            return connectors;
                        }

                    """);
        }
        if (pollSources.isEmpty()) {
            sb.append("    static Map<String, Poller> pollers(Function<String, String> env) {\n        return Map.of();\n    }\n\n");
        } else {
            sb.append("""
                        static Map<String, Poller> pollers(Function<String, String> env) {
                            Map<String, Poller> pollers = new LinkedHashMap<>();
                            Connectors.pollers(new UrlGuard(allowPrivate(env), hosts(env)),
                                    Extensions.load(Profile.fromEnvironment())).forEach((name, p) -> { // built-in sources plus those of extensions (fs, jdbc)
                                if (Processes.POLL_SOURCES.contains(name)) {
                                    pollers.put(name, p); // only the sources the triggers poll
                                }
                            });
                            return pollers;
                        }

                    """);
        }
        if (providers.isEmpty()) {
            sb.append("    static Map<String, WebhookProvider> providers() {\n        return Map.of();\n    }\n");
        } else {
            sb.append("""
                        static Map<String, WebhookProvider> providers() {
                            Map<String, WebhookProvider> providers = new LinkedHashMap<>();
                            Connectors.webhookProviders().forEach((name, p) -> {
                                if (Processes.WEBHOOK_PROVIDERS.contains(name)) {
                                    providers.put(name, p);
                                }
                            });
                            return providers;
                        }
                    """);
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String app(ReleaseOptions o, boolean agents) {
        String defaultCmd = o.target() == ReleaseOptions.Target.SERVICE ? "{ \"serve\" }" : "{ \"info\" }";
        String template = """
                package @PACKAGE@;

                import java.io.IOException;
                import java.io.InputStream;
                import java.nio.charset.StandardCharsets;
                import java.nio.file.Path;
                import java.time.Clock;
                import java.util.Map;

                import tech.kayys.wayang.embed.Cli;
                import tech.kayys.wayang.embed.EmbeddedRuntime;
                import tech.kayys.wayang.embed.ReleaseBundle;
                import tech.kayys.wayang.embed.ReleaseSecrets;
                import tech.kayys.wayang.embed.ReleaseTriggers;
                import tech.kayys.wayang.runtime.ServiceHandler;

                /**
                 * Generated by Wayang. Starts the release: reads the bundle from the classpath, takes secrets from
                 * WAYANG_SECRET_&lt;NAME&gt; or files in WAYANG_SECRETS_DIR, settings from WAYANG_CONFIG_&lt;NAME&gt;, and hands the
                 * command line to the embedded CLI (@COMMANDS@).
                 */
                public final class App {

                    private App() {
                    }

                    public static void main(String[] args) throws IOException {
                        java.util.function.Function<String, String> env = System::getenv;
                        String json;
                        try (InputStream in = App.class.getResourceAsStream("/wayang/bundle.json")) {
                            if (in == null) {
                                throw new IllegalStateException("The release bundle is missing from the jar");
                            }
                            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                        }
                        ReleaseBundle bundle = ReleaseBundle.parse(json);
                        Map<String, ServiceHandler.Connector> connectors = Wiring.connectors(env);
                        String dir = env.apply("WAYANG_SECRETS_DIR");
                        var secrets = ReleaseSecrets.secrets(dir == null || dir.isBlank() ? null : Path.of(dir), env);
                        var config = ReleaseSecrets.config(bundle.config(), env);
                        String state = env.apply("WAYANG_STATE_DIR"); // where poll cursors and conversation memory survive a restart
                        EmbeddedRuntime runtime = new EmbeddedRuntime(bundle, connectors, @INVOKER@, secrets, config, Clock.systemUTC(),
                                tech.kayys.wayang.embed.FileConversationMemory.forDir(state));
                        ReleaseTriggers triggers = new ReleaseTriggers(bundle, runtime, secrets, Wiring.pollers(env), Wiring.providers(), Clock.systemUTC(),
                                state == null || state.isBlank() ? null : Path.of(state));
                        String[] cmd = args.length == 0 ? new String[] @DEFAULT@ : args;
                        System.exit(Cli.run(cmd, runtime, triggers, env, secrets, System.in, System.out, System.err));
                    }
                }
                """;
        return template.replace("@PACKAGE@", o.packageName())
                .replace("@COMMANDS@", o.target() == ReleaseOptions.Target.SERVICE ? "serve by default" : "run, check, info, doctor")
                .replace("@INVOKER@", agents ? "Agents.invoker(env, secrets, config, connectors)" : "null").replace("@DEFAULT@", defaultCmd);
    }

    private static String processes(ReleaseOptions o, ReleaseBundle b) {
        StringBuilder consts = new StringBuilder();
        StringBuilder versions = new StringBuilder();
        Set<String> names = new TreeSet<>();
        for (ReleaseBundle.Definition d : b.definitions()) {
            if (!d.kind().equals("PROCESS")) {
                continue;
            }
            String base = d.id().toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
            if (base.isEmpty() || Character.isDigit(base.charAt(0))) {
                base = "P_" + base;
            }
            String n = base;
            int i = 2;
            while (!names.add(n)) {
                n = base + "_" + i++;
            }
            consts.append("    public static final String ").append(n).append(" = \"").append(java(d.id())).append("\";\n");
            versions.append("        v.put(").append(n).append(", ").append(d.version()).append(");\n");
        }
        return """
                package %1$s;

                import java.util.Map;
                import java.util.Set;
                import java.util.TreeMap;

                /** Generated by Wayang: the process ids of this release and the version of each that was published. */
                public final class Processes {

                %2$s
                    /** Connectors the workflows call (only these are wired). */
                    public static final Set<String> CONNECTORS = Set.of(%3$s);

                    /** Poll sources the triggers use (only these are wired). */
                    public static final Set<String> POLL_SOURCES = Set.of(%5$s);

                    /** Webhook providers the triggers use (only these are wired). */
                    public static final Set<String> WEBHOOK_PROVIDERS = Set.of(%6$s);

                    /** Published version of each process. */
                    public static final Map<String, Integer> VERSIONS = versions();

                    private Processes() {
                    }

                    private static Map<String, Integer> versions() {
                        Map<String, Integer> v = new TreeMap<>();
                %4$s        return Map.copyOf(v);
                    }
                }
                """.formatted(o.packageName(), consts.toString().stripTrailing(), connectorList(b), versions,
                quoted(b.triggers().stream().filter(t -> !t.webhook() && !t.schedule()).map(t -> String.valueOf(t.config().get("source"))).collect(java.util.stream.Collectors.toCollection(TreeSet::new))),
                quoted(b.triggers().stream().filter(t -> t.webhook() && t.provider() != null).map(ReleaseBundle.Trigger::provider).collect(java.util.stream.Collectors.toCollection(TreeSet::new))));
    }

    private static String quoted(Set<String> names) {
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append('"').append(java(n)).append('"');
        }
        return sb.toString();
    }

    /**
     * An agent's tools run through the connectors of the release too, so the ones it names must be wired in. A tool type with no
     * connector is not an error here: the agent is told, at call time, that it has no such tool.
     */
    /**
     * Adds the connector types that agent and skill tools use. A tool whose type is not a connector available in this release (not
     * registered, or an extension the profile leaves out) fails the release, naming the definition and tool: shipping it would leave a
     * tool the model is offered but can never run.
     */
    private static void addAgentToolConnectors(ReleaseBundle b, Set<String> used, Set<String> known) {
        List<String> unavailable = new ArrayList<>();
        for (ReleaseBundle.Definition d : b.definitions()) {
            if ((d.kind().equals("AGENT") || d.kind().equals("SKILL")) && d.document().get("tools") instanceof List<?> tl) {
                for (Object t : tl) {
                    if (t instanceof Map<?, ?> tm && tm.get("type") instanceof String type) {
                        if (type.equals(SubAgentGraph.TOOL_TYPE)) {
                            continue; // calls another agent of this release: built in, no connector (checked by subAgentNote)
                        }
                        if (known.contains(type) || type.equals(tech.kayys.wayang.embed.AgentActions.NAME)) {
                            used.add(type);
                        } else {
                            unavailable.add(d.kind().toLowerCase() + " '" + d.id() + "' tool '" + tm.get("name") + "' (type '" + type + "')");
                        }
                    }
                }
            }
        }
        if (!unavailable.isEmpty()) {
            throw new IllegalArgumentException("These tools use a connector type that is not available in this release: " + unavailable);
        }
    }

    /**
     * Agents that call other agents ({@code agent} tools): the graph must be sound, or the release is refused here rather than at run
     * time: no cycle, no callee missing from the bundle, no callee with approval-gated tools. Returns the release note listing who can
     * call whom, or null when no agent calls another.
     */
    private static String subAgentNote(ReleaseBundle b, ReleaseOptions o) {
        boolean any = false;
        for (ReleaseBundle.Definition d : b.definitions()) {
            if ((d.kind().equals("AGENT") || d.kind().equals("SKILL")) && d.document().get("tools") instanceof List<?> tl) {
                for (Object t : tl) {
                    any |= t instanceof Map<?, ?> tm && SubAgentGraph.TOOL_TYPE.equals(tm.get("type"));
                }
            }
        }
        if (!any) {
            return null;
        }
        if (o.target() == ReleaseOptions.Target.GAMELAN) {
            // the Gamelan executors run agents through ReleaseComponents, which does not provide the agent tool: refuse rather than ship a tool that can never run
            throw new IllegalArgumentException("Agents that call other agents run in STANDALONE and SERVICE releases; the Gamelan target does not provide the agent tool yet");
        }
        Map<String, tech.kayys.wayang.agent.AgentSpec> agents = new tech.kayys.wayang.embed.ReleaseDefinitions(b).agents();
        List<String> problems = SubAgentGraph.problems(agents);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Agents calling agents: " + String.join("; ", problems));
        }
        List<String> lines = new ArrayList<>();
        for (String id : new TreeSet<>(agents.keySet())) {
            List<String> closure = SubAgentGraph.closure(id, agents);
            if (!closure.isEmpty()) {
                lines.add(id + " -> " + String.join(", ", closure));
            }
        }
        return "Agents call other agents of this release (agent -> every agent it can reach): " + String.join("; ", lines)
                + ". Each call is a fresh conversation answered by the callee with its own prompt, persona and guardrails; at most "
                + tech.kayys.wayang.embed.SubAgents.DEFAULT_MAX_DEPTH + " levels deep and " + tech.kayys.wayang.embed.SubAgents.DEFAULT_MAX_CALLS
                + " sub-agent calls per run, and a callee never outlives its caller's timeout.";
    }

    private static String connectorList(ReleaseBundle b) {
        Set<String> used = new TreeSet<>();
        for (ReleaseBundle.Definition d : b.definitions()) {
            if (d.kind().equals("PROCESS")) {
                collectConnectors(d.document().get("elements"), used);
            }
        }
        addAgentToolConnectors(b, used, Connectors.defaults(new tech.kayys.wayang.connectors.UrlGuard(false, Set.of()),
                tech.kayys.wayang.runtime.Extensions.load(tech.kayys.wayang.runtime.Profile.fromEnvironment())).keySet());
        used.remove(tech.kayys.wayang.embed.AgentActions.NAME);
        StringBuilder sb = new StringBuilder();
        for (String c : used) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append('"').append(java(c)).append('"');
        }
        return sb.toString();
    }

    private static String agentsStub(ReleaseOptions o) {
        return """
                package %1$s;

                import java.util.Map;
                import java.util.function.Function;

                import tech.kayys.wayang.agent.AgentInvoker;
                import tech.kayys.wayang.embed.LlmAgentInvoker;
                import tech.kayys.wayang.runtime.ConfigResolver;
                import tech.kayys.wayang.runtime.SecretResolver;
                import tech.kayys.wayang.runtime.ServiceHandler;

                /**
                 * Generated by Wayang. Where the agent tasks of this release run. The default is the built-in tool-calling loop over a chat model
                 * (agent model "provider/model": openai, anthropic, ollama, openrouter, groq, together, mistral, deepseek, vllm; key = the secret
                 * llm.<provider>.api-key, endpoint = WAYANG_LLM_<PROVIDER>_URL, the agent's tools = connectors of this release). Replace the
                 * body to run agents elsewhere (for example over Andalus): anything that implements AgentInvoker works.
                 */
                public final class Agents {

                    private Agents() {
                    }

                    public static AgentInvoker invoker(Function<String, String> env, SecretResolver secrets, ConfigResolver config,
                            Map<String, ServiceHandler.Connector> connectors) {
                        return new LlmAgentInvoker(connectors, secrets, config, env);
                    }
                }
                """.formatted(o.packageName());
    }

    private static String dockerfile(ReleaseOptions o) {
        return """
                # Generated by Wayang. Build: docker build -t %1$s . ; run: docker run -p %2$d:%2$d -e WAYANG_API_KEY=... --env-file .env %1$s
                FROM maven:3.9-eclipse-temurin-21 AS build
                WORKDIR /src
                COPY pom.xml .
                COPY src src
                RUN mvn -q -B package -DskipTests

                FROM eclipse-temurin:21-jre
                RUN useradd --system --uid 10001 --no-create-home wayang
                WORKDIR /app
                COPY --from=build /src/target/app.jar app.jar
                COPY --from=build /src/target/lib lib
                USER 10001
                ENV WAYANG_BIND=0.0.0.0 WAYANG_PORT=%2$d WAYANG_PROFILE=%3$s
                EXPOSE %2$d
                ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
                """.formatted(o.artifactId(), o.port(), o.profile());
    }

    private static String envExample(ReleaseOptions o, ReleaseBundle b, List<String> secrets) {
        StringBuilder sb = new StringBuilder("# Copy to .env (never commit it). Values are examples.\n");
        if (o.target() == ReleaseOptions.Target.GAMELAN) {
            sb.append(GamelanTemplates.envExample(List.of()));
        }
        if (o.target() != ReleaseOptions.Target.STANDALONE) {
            sb.append("WAYANG_API_KEY=change-me-to-a-long-random-string\nWAYANG_PORT=").append(o.port()).append("\nWAYANG_BIND=0.0.0.0\n");
        }
        sb.append("# WAYANG_SECRETS_DIR=/run/secrets   # or one file per secret, named exactly as the secret\n");
        sb.append("# WAYANG_REQUIRE_SECRETS=true       # refuse to start while a secret is missing\n");
        sb.append("# WAYANG_CONNECTORS_ALLOWED_HOSTS=api.example.com,hooks.slack.com\n");
        sb.append("# WAYANG_CONNECTORS_ALLOW_PRIVATE=false\n");
        if (!b.triggers().isEmpty()) {
            sb.append("# WAYANG_STATE_DIR=/var/lib/wayang   # keeps poll cursors across restarts\n");
        }
        sb.append("\n# Secrets this release needs\n");
        for (String s : secrets) {
            sb.append(ReleaseSecrets.envName("WAYANG_SECRET_", s)).append("=\n");
        }
        sb.append("\n# Settings (the value in the bundle is the default; uncomment to override)\n");
        for (String k : b.requiredConfig()) {
            String v = b.config().get(k);
            sb.append("# ").append(ReleaseSecrets.envName("WAYANG_CONFIG_", k)).append('=').append(v == null ? "" : v.replace('\n', ' ')).append('\n');
        }
        return sb.toString();
    }

    private static String readme(ReleaseOptions o, ReleaseBundle b, List<String> processes, List<String> components, List<ReleaseArtifactCatalog.Artifact> artifacts, Set<String> connectors, boolean agents, List<String> secrets,
            List<String> notes) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(safe(b.name())).append(" (Wayang release)\n\n");
        sb.append("Generated from a published Wayang bundle (sha256 `").append(b.sha256().isEmpty() ? "n/a" : b.sha256()).append("`). ");
        sb.append("Change the workflows in Wayang and release again; do not edit `src/main/resources/wayang/bundle.json`.\n\n");
        sb.append("Target: **").append(o.target()).append("**. Processes: ").append(String.join(", ", processes.stream().map(p -> "`" + p + "`").toList())).append(".\n\n");
        sb.append("Resolved components: ").append(String.join(", ", components.stream().map(p -> "`" + p + "`").toList())).append(". See `src/main/resources/wayang/component-lock.json` for component contracts.\n\n");
        sb.append("Resolved internal Maven artifacts: ").append(String.join(", ", artifacts.stream().map(a -> "`" + a.artifactId() + ":" + a.version() + "`").toList())).append(". See `src/main/resources/wayang/artifact-lock.json` for the catalogued internal artifact graph.\n\n");
        if (o.target() == ReleaseOptions.Target.GAMELAN) {
            sb.append("## Build and run\n\n```\nmvn -q package\njava -jar target/quarkus-app/quarkus-run.jar   # needs WAYANG_GAMELAN_ENDPOINT; see .env.example\n```\n\n");
            sb.append("Start runs with `POST /v1/processes/{id}/runs` (below). `GET /readyz` tells whether the workflows are deployed and the secrets present.\n\n");
        } else {
            sb.append("## Build and run\n\n```\nmvn -q package\njava -jar target/app.jar check        # what is missing?\n");
            if (!processes.isEmpty()) {
                sb.append("java -jar target/app.jar run ").append(processes.get(0)).append(" --input input.json\n");
            }
            if (o.target() == ReleaseOptions.Target.SERVICE) {
                sb.append("java -jar target/app.jar serve        # HTTP on WAYANG_PORT (default ").append(o.port()).append(")\n");
            }
            sb.append("```\n\nExit codes of `run`: 0 completed, 1 failed, 2 still waiting (a task or timer), 64 bad usage.\n\n");
        }
        if (o.target() != ReleaseOptions.Target.STANDALONE) {
            sb.append("## HTTP\n\nSend `Authorization: Bearer $WAYANG_API_KEY` on everything under `/v1`. `/healthz` and `/readyz` need no key (use them as probes).\n\n");
            if (agents) {
                sb.append("Agents are reachable directly: `GET /v1/agents`, and `POST /v1/agents/{id}/chat` with `{\"message\": \"...\", \"chatId\": \"...\"}` (the answer is `reply`). The agent's memory, persona and guardrails apply; templates see the message as `event.text` and the chat as `event.chatId`.\n\n");
            }
            sb.append("```\nPOST /v1/processes/{id}/runs   {\"input\": {...}}\nGET  /v1/runs/{id}   GET /v1/runs\nPOST /v1/runs/{id}/cancel\nPOST /v1/tasks/{token}/complete   {\"outputs\": {...}}\nGET  /v1/release\n```\n\n");
        }
        sb.append("## Configuration\n\nSee `.env.example`. Secrets are read from `WAYANG_SECRET_<NAME>` or from files in `WAYANG_SECRETS_DIR`; settings from ");
        sb.append("`WAYANG_CONFIG_<NAME>` (the bundled value is the default). Secrets are never in the bundle.\n\n");
        sb.append("Needs ").append(secrets.size()).append(" secret(s)").append(connectors.isEmpty() ? "" : "; connectors used: " + String.join(", ", connectors))
                .append(agents ? "; agent tasks (model keys are secrets `llm.<provider>.api-key`; see `Agents.java`)" : "").append(".\n\n## Know before you deploy\n\n");
        for (String n : notes) {
            sb.append("- ").append(n).append('\n');
        }
        return sb.toString();
    }

    private static String kubernetes(ReleaseOptions o, List<String> secrets) {
        StringBuilder sec = new StringBuilder();
        for (String s : secrets) {
            sec.append("  ").append(ReleaseSecrets.envName("WAYANG_SECRET_", s)).append(": \"\"\n");
        }
        return """
                # Generated by Wayang. Fill the Secret (or use your secret manager), set the image, then kubectl apply -f.
                apiVersion: v1
                kind: Secret
                metadata:
                  name: %1$s
                type: Opaque
                stringData:
                  WAYANG_API_KEY: ""
                %2$s---
                apiVersion: apps/v1
                kind: Deployment
                metadata:
                  name: %1$s
                spec:
                  replicas: 1   # runs are in memory: more than one replica splits runs and tasks between pods
                  selector:
                    matchLabels: { app: %1$s }
                  template:
                    metadata:
                      labels: { app: %1$s }
                      annotations:
                        prometheus.io/scrape: "false"   # /metrics needs the API key: scrape it with a bearer-token ServiceMonitor
                    spec:
                      terminationGracePeriodSeconds: 40  # preStop 5s + drain (WAYANG_SHUTDOWN_GRACE_SECONDS, default 20) + margin
                      securityContext:
                        runAsNonRoot: true
                        runAsUser: 10001
                        seccompProfile: { type: RuntimeDefault }
                      containers:
                        - name: app
                          image: %1$s:%3$s
                          ports:
                            - containerPort: %4$d
                          envFrom:
                            - secretRef: { name: %1$s }
                          lifecycle:
                            preStop:
                              sleep: { seconds: 5 }    # let the Service stop routing before the drain starts (Kubernetes 1.30+)
                          startupProbe:
                            httpGet: { path: /healthz, port: %4$d }
                            periodSeconds: 2
                            failureThreshold: 30
                          readinessProbe:
                            httpGet: { path: /readyz, port: %4$d }
                          livenessProbe:
                            httpGet: { path: /healthz, port: %4$d }
                          resources:
                            requests: { cpu: 100m, memory: 256Mi }
                            limits: { memory: 512Mi }
                          securityContext:
                            allowPrivilegeEscalation: false
                            readOnlyRootFilesystem: true
                            capabilities: { drop: [ALL] }
                ---
                apiVersion: v1
                kind: Service
                metadata:
                  name: %1$s
                spec:
                  selector: { app: %1$s }
                  ports:
                    - port: %4$d
                      targetPort: %4$d
                """.formatted(o.artifactId(), sec, o.version(), o.port());
    }

    // ------------------------------------------------------------------ escaping

    static String xmlText(String s) {
        return xml(s);
    }

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;");
    }

    private static String java(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20 || c > 0x7e) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Text that ends up in a comment, a title or a markdown heading: no markup, no line breaks, bounded. */
    static String safe(String s) {
        String t = s == null ? "release" : s.replaceAll("[^A-Za-z0-9 ._()-]", "").strip();
        t = t.length() > 80 ? t.substring(0, 80) : t;
        return t.isEmpty() ? "release" : t;
    }
}
