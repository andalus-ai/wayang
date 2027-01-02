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
        return generate(bundleJson, o, ReleaseTemplates.Overrides.fromEnvironment());
    }

    /**
     * As {@link #generate(String, ReleaseOptions)}, with the operator's templates from {@code templatesDir} (see {@link ReleaseTemplates.Overrides}):
     * they may replace the Dockerfile, ignore files, {@code .env.example}, {@code deploy/kubernetes.yaml} and the README, nothing else.
     */
    public static Project generate(String bundleJson, ReleaseOptions o, java.nio.file.Path templatesDir) {
        return generate(bundleJson, o, templatesDir == null ? ReleaseTemplates.Overrides.NONE : ReleaseTemplates.Overrides.load(templatesDir));
    }

    private static Project generate(String bundleJson, ReleaseOptions o, ReleaseTemplates.Overrides overrides) {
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
        used.remove(tech.kayys.wayang.embed.ApprovalLinks.NAME); // built in: the release signs links with its own secret and serves /approve
        String subAgents = subAgentNote(bundle, o);
        AgentDelegationCompatibility.Assessment delegationCompatibility = subAgents == null ? null
                : AgentDelegationCompatibility.forRelease(o);
        List<String> unknown = used.stream().filter(c -> !known.contains(c)).toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("These connectors are not available in a release: " + unknown);
        }
        ComponentLockfile.Result componentLock = ComponentLockfile.create(bundle, profile, extensions, used);
        ProjectDependencyGraph.Result dependencyGraph = ProjectDependencyGraph.create(bundle, componentLock.json(), used);
        ProjectDependencyGraph.validateLockConsistency(dependencyGraph, componentLock);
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
        if (used.stream().anyMatch(KNOWLEDGE_CONNECTORS::contains)) {
            additionalPomRoots.add("wayang-knowledge");
            if (used.contains("rag-ingest")) additionalPomRoots.add("wayang-rag-pdf");
        }
        if (used.stream().anyMatch(ENDPOINTS_CONNECTORS::contains) || pollSources.stream().anyMatch(ENDPOINTS_POLL_SOURCES::contains)) {
            additionalPomRoots.add("wayang-endpoints");
        }
        if (used.stream().anyMatch(KAFKA_CONNECTORS::contains) || pollSources.stream().anyMatch(KAFKA_POLL_SOURCES::contains)) {
            additionalPomRoots.add("wayang-endpoints-kafka");
        }
        if (used.stream().anyMatch(SFTP_CONNECTORS::contains) || pollSources.stream().anyMatch(SFTP_POLL_SOURCES::contains)) {
            additionalPomRoots.add("wayang-endpoints-sftp");
        }
        if (used.stream().anyMatch(FTP_CONNECTORS::contains) || pollSources.stream().anyMatch(FTP_POLL_SOURCES::contains)) {
            additionalPomRoots.add("wayang-endpoints-ftp");
        }
        if (used.stream().anyMatch(AMQP_CONNECTORS::contains) || pollSources.stream().anyMatch(AMQP_POLL_SOURCES::contains)) {
            additionalPomRoots.add("wayang-endpoints-amqp");
        }
        if (used.stream().anyMatch(JMS_CONNECTORS::contains)) {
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
        Set<String> runtimeProviderIds = new TreeSet<>();
        if (bundle.provenance() != null) {
            runtimeProviderIds.addAll(bundle.provenance().runtimeProviderIds());
            bundle.provenance().definitionRequirements().forEach(requirement ->
                    runtimeProviderIds.addAll(requirement.runtimeProviderIds()));
        }
        pomRoots = new ArrayList<>(ReleaseArtifactCatalog.minimalPomRoots(
                componentLock.componentIds(), runtimeProviderIds, mavenGamelanTarget, pomRoots));
        ReleaseArtifactLockfile.Result artifactLock = ReleaseArtifactLockfile.create(
                componentLock.componentIds(), List.copyOf(runtimeProviderIds),
                o.wayangVersion(), mavenGamelanTarget, pomRoots);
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
            notes.add(delegationCompatibility.releaseNote());
        }
        if (!bundle.triggers().isEmpty()) {
            notes.add("Triggers run in `serve` only. Webhooks are served at /hooks/<id> (shared-secret ones read the secret trigger.<id>, i.e. WAYANG_SECRET_TRIGGER_<ID>; "
                    + "the old secret shown at creation cannot be reused). Poll cursors are kept in memory unless WAYANG_STATE_DIR is set, so a restart without it re-reads from the start.");
        }
        boolean gamelan = o.target() == ReleaseOptions.Target.GAMELAN;
        if (gamelan && o.engine() == ReleaseOptions.Engine.EMBEDDED) {
            notes.add("Runs are durable: the Gamelan engine runs inside this process and keeps its state as files under WAYANG_DATA_DIR (default ./data), so a restart "
                    + "or crash resumes waiting runs. Mount a volume there and run exactly one replica: this is the single-writer edition for demos, desktops and "
                    + "small installs, not a highly available one. Gamelan's own REST API listens on 127.0.0.1 only; the public API is this release's.");
            notes.add("It needs a JDK 25 (Gamelan is compiled for it) and Quarkus 4.x. The generated project needs tech.kayys.wayang:wayang-gamelan-worker and wayang-embed"
                    + (needsConnectors ? " and wayang-connectors" : "") + " version " + o.wayangVersion() + ", and the Gamelan engine, runtime-core, executor-registry and "
                    + "the local SDKs version " + o.gamelanVersion() + ", from repositories you control. The workflows are deployed at start as release~<process>; /readyz stays 503 until that worked. "
                    + "This target has no `check`/`run`/`info` commands.");
        } else if (gamelan) {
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
        // Files that come from templates (templates/files.manifest): pom.xml, Dockerfile, ignore files, .env.example, README, application.properties,
        // deploy/kubernetes.yaml. The pom's optional dependencies are the artifact lock's roots after the runtime itself, so they cannot drift apart.
        ReleaseModel.Facts facts = new ReleaseModel.Facts(processes, componentLock.componentIds(),
                artifactLock.artifacts().stream().map(a -> a.artifactId() + ":" + a.version()).toList(), used, agents, notes,
                pomRoots.subList(1, pomRoots.size()));
        Map<String, Object> model = ReleaseModel.of(o, bundle, secrets, facts);
        Map<String, String> templated = ReleaseTemplates.render(model, overrides);
        String generatedPom = templated.get("pom.xml");
        // Keep the generated direct Wayang dependencies in lockstep with the publisher's selected roots.
        ReleaseArtifactPomVerifier.verify(generatedPom, verifiedArtifactLock);
        f.put("src/main/resources/wayang/bundle.json", bundleJson.getBytes(StandardCharsets.UTF_8));
        Map<String, Object> agentPackageLock = agentPackageLock(bundleJson);
        if (!agentPackageLock.isEmpty()) {
            f.put("src/main/resources/wayang/agent-packages.lock.json", Json.write(agentPackageLock).getBytes(StandardCharsets.UTF_8));
        }
        f.put("src/main/resources/wayang/component-lock.json", componentLock.json().getBytes(StandardCharsets.UTF_8));
        f.put("src/main/resources/wayang/project-dependency-graph.json", dependencyGraph.json().getBytes(StandardCharsets.UTF_8));
        f.put("src/main/resources/wayang/artifact-lock.json", artifactLock.json().getBytes(StandardCharsets.UTF_8));
        f.put("scripts/verify-release-dependencies.py", dependencyVerificationScript().getBytes(StandardCharsets.UTF_8));
        templated.forEach((path, text) -> {
            if (f.put(path, text.getBytes(StandardCharsets.UTF_8)) != null) {
                throw new IllegalStateException("The release already has " + path + "; a template must not replace a generated file");
            }
        });
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("format", "wayang.release");
        meta.put("target", o.target().name());
        meta.put("project", bundle.name());
        meta.put("bundleSha256", bundle.sha256());
        meta.put("wayangVersion", o.wayangVersion());
        if (gamelan) {
            meta.put("gamelanVersion", o.gamelanVersion());
            if (o.engine() != ReleaseOptions.Engine.REMOTE) {
                meta.put("engine", o.engine().name()); // absent means REMOTE: releases made before the option existed stay byte-identical
            }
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
        Map<String, String> overridden = overrides.used(model);
        if (!overridden.isEmpty()) {
            meta.put("templateOverrides", overridden); // template name to SHA-256: a release built from an operator's templates says so
        }
        meta.put("connectors", new ArrayList<>(used));
        meta.put("triggers", bundle.triggers().stream().map(ReleaseBundle.Trigger::id).toList());
        f.put("src/main/resources/wayang/release.json", Json.write(meta).getBytes(StandardCharsets.UTF_8));
        if (!bundle.typedDefinitions().isEmpty()) {
            Map<String, Object> typedDocument = new LinkedHashMap<>();
            typedDocument.put("format", "wayang.typed-definitions");
            typedDocument.put("formatVersion", 1);
            typedDocument.put("definitions", bundle.typedDefinitions().stream()
                    .sorted(java.util.Comparator.comparing(ReleaseBundle.TypedDefinition::apiVersion)
                            .thenComparing(ReleaseBundle.TypedDefinition::id))
                    .map(d -> Map.of("apiVersion", d.apiVersion(), "id", d.id(),
                            "publishedVersion", d.version(), "document", d.document()))
                    .toList());
            f.put("src/main/resources/wayang/typed-definitions.json",
                    Json.write(typedDocument).getBytes(StandardCharsets.UTF_8));
        }
        f.put("src/main/resources/wayang/release-manifest.json", releaseManifest(bundle, o, componentLock, dependencyGraph, artifactLock, used, secrets, f, delegationCompatibility).getBytes(StandardCharsets.UTF_8));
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
            ReleaseArtifactLockfile.Result artifactLock, Set<String> connectors, List<String> secretRefs, Map<String, byte[]> releaseFiles,
            AgentDelegationCompatibility.Assessment delegationCompatibility) {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("format", "wayang.release-manifest");
        manifest.put("formatVersion", 1);
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("workspaceFormat", "wayang.workspace");
        source.put("workspaceSha256", bundle.sha256());
        source.put("projectName", bundle.name());
        source.put("runtimeComponentRequirements", bundle.requiredRuntimeComponents());
        source.put("definitions", bundle.definitions().stream()
                .sorted(java.util.Comparator.comparing(ReleaseBundle.Definition::kind)
                        .thenComparing(ReleaseBundle.Definition::id))
                .map(d -> Map.of("kind", d.kind(), "id", d.id(), "publishedVersion", d.version()))
                .toList());
        source.put("typedDefinitions", bundle.typedDefinitions().stream()
                .sorted(java.util.Comparator.comparing(ReleaseBundle.TypedDefinition::apiVersion)
                        .thenComparing(ReleaseBundle.TypedDefinition::id))
                .map(d -> Map.of("apiVersion", d.apiVersion(), "id", d.id(), "publishedVersion", d.version()))
                .toList());
        if (bundle.provenance() != null) {
            var p = bundle.provenance();
            Map<String, Object> provenance = new LinkedHashMap<>();
            if (p.sourceTenantId() != null) provenance.put("sourceTenantId", p.sourceTenantId());
            if (p.sourceProjectId() != null) provenance.put("sourceProjectId", p.sourceProjectId());
            provenance.put("inventoryStatus", p.inventoryStatus());
            provenance.put("capabilityPacks", p.capabilityPacks().stream().map(x -> Map.of("id", x.id(), "version", x.version())).toList());
            provenance.put("nodeDescriptors", p.nodeDescriptors().stream().map(x -> Map.of("typeId", x.typeId(),
                    "descriptorVersion", x.descriptorVersion(), "capabilityPack", x.capabilityPack(),
                    "capabilityPackVersion", x.capabilityPackVersion())).toList());
            provenance.put("engineAdapters", p.engineAdapters().stream().map(x -> Map.of("id", x.id(), "version", x.version())).toList());
            provenance.put("definitionRequirements", p.definitionRequirements().stream().map(x -> Map.of(
                    "selector", x.selector(), "nodeTypeIds", x.nodeTypeIds(),
                    "engineAdapterIds", x.engineAdapterIds(), "componentRoots", x.componentRoots())).toList());
            source.put("provenance", provenance);
        }
        manifest.put("source", source);
        manifest.put("deployment", Map.of(
                "target", options.target().name(),
                "wayangVersion", options.wayangVersion(),
                "runtimeArtifacts", artifactLock.artifacts().stream()
                        .map(a -> Map.of("groupId", ReleaseArtifactCatalog.GROUP_ID,
                                "artifactId", a.artifactId(), "version", a.version()))
                        .toList()));
        if (delegationCompatibility != null) {
            manifest.put("agentDelegation", delegationCompatibility.toDocument());
        }
        manifest.put("resolvedComponents", componentLock.componentIds().stream().sorted().toList());
        manifest.put("connectors", connectors.stream().sorted().toList());
        manifest.put("requiredSecretRefs", secretRefs.stream().distinct().sorted().toList());
        manifest.put("locks", Map.of(
                "componentLockSha256", componentLock.sha256(),
                "projectDependencyGraphSha256", dependencyGraph.sha256(),
                "artifactLockSha256", artifactLock.sha256()));
        Map<String, String> fileDigests = new TreeMap<>();
        Map.of("wayang/bundle.json", "src/main/resources/wayang/bundle.json",
                "wayang/component-lock.json", "src/main/resources/wayang/component-lock.json",
                "wayang/project-dependency-graph.json", "src/main/resources/wayang/project-dependency-graph.json",
                "wayang/artifact-lock.json", "src/main/resources/wayang/artifact-lock.json")
                .forEach((resource, path) -> {
                    byte[] bytes = releaseFiles.get(path);
                    if (bytes == null) throw new IllegalStateException("Release integrity input is missing: " + path);
                    fileDigests.put(resource, sha256(bytes));
                });
        manifest.put("files", fileDigests);
        Map<String, Object> unresolved = new LinkedHashMap<>();
        if (bundle.provenance() == null) {
            unresolved.put("tenantAndProjectIds", "not-carried-by-legacy-wayang.workspace/v1");
            unresolved.put("capabilityPackVersions", "not-carried-by-legacy-wayang.workspace/v1");
            unresolved.put("nodeDescriptorVersions", "not-carried-by-legacy-wayang.workspace/v1");
            unresolved.put("engineAdapterVersions", "not-carried-by-legacy-wayang.workspace/v1");
        } else if (!bundle.provenance().inventoryStatus().equals("resolved")) {
            unresolved.put("capabilityPackVersions", "provenance-inventory-" + bundle.provenance().inventoryStatus());
            unresolved.put("nodeDescriptorVersions", "provenance-inventory-" + bundle.provenance().inventoryStatus());
            unresolved.put("engineAdapterVersions", "provenance-inventory-" + bundle.provenance().inventoryStatus());
        }
        unresolved.put("binaryArtifactDigests", "provided separately by signed wayang.artifact-digests manifest");
        manifest.put("unresolvedContractInputs", unresolved);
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

    private static String sha256(byte[] value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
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
    static final Set<String> MCP_CONNECTORS = Set.of("openapi");
    static final Set<String> MULTIMODAL_CONNECTORS = Set.of("image-generate", "comfyui", "transcribe", "speak", "describe");

    /**
     * The constant name of each process of the release, for Processes.java: the id in capitals, anything else an underscore, a leading digit
     * prefixed, a clash numbered. Each entry has {@code const}, {@code id} and {@code version}.
     */
    static List<Map<String, Object>> processConstants(ReleaseBundle b) {
        List<Map<String, Object>> out = new ArrayList<>();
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
            out.add(Map.of("const", n, "id", d.id(), "version", d.version()));
        }
        return out;
    }

    /** The poll sources of the release's triggers (a schedule has none). */
    static Set<String> pollSourcesOf(ReleaseBundle b) {
        return b.triggers().stream().filter(t -> !t.webhook() && !t.schedule()).map(t -> String.valueOf(t.config().get("source")))
                .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
    }

    /** The webhook providers of the release's triggers. */
    static Set<String> providersOf(ReleaseBundle b) {
        return b.triggers().stream().filter(t -> t.webhook() && t.provider() != null).map(ReleaseBundle.Trigger::provider)
                .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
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

    /** The connectors the workflows and the agents' tools call: the only ones Wiring.java wires. */
    static Set<String> wiredConnectors(ReleaseBundle b) {
        Set<String> used = new TreeSet<>();
        for (ReleaseBundle.Definition d : b.definitions()) {
            if (d.kind().equals("PROCESS")) {
                collectConnectors(d.document().get("elements"), used);
            }
        }
        addAgentToolConnectors(b, used, Connectors.defaults(new tech.kayys.wayang.connectors.UrlGuard(false, Set.of()),
                tech.kayys.wayang.runtime.Extensions.load(tech.kayys.wayang.runtime.Profile.fromEnvironment())).keySet());
        used.remove(tech.kayys.wayang.embed.AgentActions.NAME);
        return used;
    }


    // ------------------------------------------------------------------ escaping

    static String xmlText(String s) {
        return xml(s);
    }

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;");
    }

    static String java(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n' || c == '\r') {
                sb.append(c == '\n' ? "\\n" : "\\r"); // a unicode escape for a line break would end the line inside the literal: the compiler reads escapes before the lexer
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
