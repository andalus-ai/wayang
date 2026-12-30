package tech.kayys.wayang.api.project;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.config.ConfigService;
import tech.kayys.wayang.api.config.ConfigStore;
import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.CapabilityPackRegistry;
import tech.kayys.wayang.api.definition.EngineAdapterRegistry;
import tech.kayys.wayang.api.definition.DefinitionRequirementExtractorRegistry;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.api.run.EventBus;
import tech.kayys.wayang.api.secret.InMemorySecretStore;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.run.ReferenceRunEngine;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.run.RunEngine;
import tech.kayys.wayang.api.secret.SecretCipher;
import tech.kayys.wayang.api.secret.SecretService;
import tech.kayys.wayang.api.trigger.Trigger;
import tech.kayys.wayang.api.trigger.TriggerService;
import tech.kayys.wayang.api.trigger.TriggerStore;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;
import tech.kayys.wayang.agent.AgentPackageLock;
import tech.kayys.wayang.agent.InstalledAgent;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.Poller;
import tech.kayys.wayang.runtime.WaitRegistry;

class ReleaseServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-02-03T04:05:06Z"), ZoneOffset.UTC);
    private final WaitRegistry.InMemory waits = new WaitRegistry.InMemory();
    private final DefinitionStore store = new DefinitionStore.InMemory();
    private final ProjectStore projects = new ProjectStore.InMemory();
    private final EventBus bus = new EventBus();
    private final RunEngine engine = new ReferenceRunEngine(store, waits, Map.of(), (spec, in) -> Map.of(), bus, clock);
    private final WayangApi api = new WayangApi(store, projects, engine, waits, bus, clock);
    private final ConfigService config = new ConfigService(new ConfigStore.InMemory(), x -> projects.get(x[0], x[1]).isPresent(), (t, p) -> null, clock);
    private final SecretService secrets = new SecretService(new InMemorySecretStore(), new SecretCipher(Map.of("k1", new byte[32]), "k1"), clock);
    private final Poller fake = (c, cursor) -> new Poller.Result(List.of(), "c");
    private final TriggerService triggers = new TriggerService(new TriggerStore.InMemory(), api, Map.of("fake", fake, "rss", fake), (t, n) -> "x", clock);
    private final WorkspaceService ws = new WorkspaceService(api, triggers, config, secrets, null, clock);
    private final ReleaseService releases = new ReleaseService(ws, api, "0.0.1");

    private final Principal acme = new Principal("acme", "ann", Set.of(Role.ADMIN));
    private final Principal viewer = new Principal("acme", "vic", Set.of(Role.VIEWER));
    private final Principal other = new Principal("globex", "gus", Set.of(Role.ADMIN));

    private static Map<String, Object> decision(String level) {
        return Map.of("id", "risk", "decisions", List.of(Map.of("name", "level", "type", "table", "hitPolicy", "FIRST",
                "inputs", List.of("amount"), "outputs", List.of("level"),
                "rules", List.of(Map.of("when", List.of(">= 1000"), "then", List.of("\"" + level + "\"")),
                        Map.of("when", List.of("-"), "then", List.of("\"low\""))))));
    }

    private static Map<String, Object> process(String id) {
        return Map.of("id", id, "name", id, "elements", List.of(Map.of("id", "s", "type", "START_EVENT"),
                Map.of("id", "rule", "type", "BUSINESS_RULE_TASK", "config", Map.of("model", "risk")),
                Map.of("id", "post", "type", "SERVICE_TASK", "config", Map.of("connector", "slack", "operation", "postMessage",
                        "botToken", "${secret:SLACK}", "inputs", Map.of("channel", "'${config:CHANNEL}'", "text", "'hi'"))),
                Map.of("id", "e", "type", "END_EVENT")),
                "flows", List.of(Map.of("id", "f1", "source", "s", "target", "rule"), Map.of("id", "f2", "source", "rule", "target", "post"),
                        Map.of("id", "f3", "source", "post", "target", "e")));
    }

    private static Map<String, Object> inProject(Map<String, Object> doc, String pid) {
        Map<String, Object> d = new LinkedHashMap<>(doc);
        d.put("studio", Map.of("projectId", pid, "layout", Map.of("s", Map.of("x", 1.0, "y", 2.0))));
        return d;
    }

    private String project() {
        String pid = api.createProject(acme, "Shop Orders!", "orders").id();
        api.saveDraft(acme, DefinitionKind.DECISION, "risk", inProject(decision("high"), pid), null);
        api.saveDraft(acme, DefinitionKind.PROCESS, "orders", inProject(process("orders"), pid), null);
        api.publish(acme, DefinitionKind.DECISION, "risk");
        api.publish(acme, DefinitionKind.PROCESS, "orders");
        triggers.create(acme, "poll1", Trigger.Kind.POLL, "orders", Map.of("source", "rss", "url", "https://example.com/feed", "everySeconds", 60));
        triggers.create(acme, "hook1", Trigger.Kind.WEBHOOK, "orders", Map.of());
        triggers.create(acme, "off1", Trigger.Kind.POLL, "orders", Map.of("source", "rss", "url", "https://example.com/off"));
        triggers.setEnabled(acme, "off1", false);
        config.put(acme, pid, "CHANNEL", "#orders");
        config.put(acme, pid, "UNUSED", "nope");
        config.put(acme, null, "REGION", "eu");
        return pid;
    }

    private static Map<String, String> unzip(byte[] zip) throws Exception {
        Map<String, String> m = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                m.put(e.getName(), new String(z.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return m;
    }

    @Test
    void explicitlyComposedExtractorRegistryIsUsedForEveryReleaseOperation() {
        String pid = project();
        var noExtractors = DefinitionRequirementExtractorRegistry.fromProviders(List.of());
        var isolated = new ReleaseService(ws, api, "0.0.1", CapabilityPackRegistry.load(),
                EngineAdapterRegistry.load(), noExtractors);

        ApiException failure = assertThrows(ApiException.class, () -> isolated.plan(acme, pid, null));
        assertTrue(failure.getMessage().contains("No trusted domain requirement extractor"),
                "release planning must use the service's composed extractor registry");
    }

    @Test
    void aReleaseCarriesItsDigestAndASignatureOnlyWhenTheServerHoldsAKey() throws Exception {
        String pid = project();
        var plain = releases.release(acme, pid, null);
        assertTrue(plain.plan().agentDelegation().isEmpty(), "no delegation calls: no compatibility claim");
        assertEquals(WorkspaceBundle.sha256Hex(plain.zip()), plain.sha256());
        assertEquals(64, plain.sha256().length());
        assertNull(plain.signature(), "no signing key: no signature");
        assertEquals(plain.sha256(), releases.release(acme, pid, null).sha256(), "the archive is deterministic");

        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        var signing = new ReleaseService(new WorkspaceService(api, triggers, config, secrets, key, clock), api, "0.0.1");
        var signed = signing.release(acme, pid, null);
        assertEquals(WorkspaceBundle.releaseSignature(signed.zip(), key), signed.signature());
        byte[] other = new byte[32];
        assertNotEquals(signed.signature(), WorkspaceBundle.releaseSignature(signed.zip(), other), "another key signs differently");
        byte[] tampered = signed.zip().clone();
        tampered[tampered.length / 2] ^= 1;
        assertNotEquals(signed.signature(), WorkspaceBundle.releaseSignature(tampered, key), "a changed archive no longer matches");
    }

    @Test
    void aReleaseCanBeSignedWithAPublicKeyAnyoneCanVerify() throws Exception {
        String pid = project();
        var kp = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var other = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        java.util.Base64.Encoder b64 = java.util.Base64.getMimeEncoder(64, "\n".getBytes());
        String priv = "-----BEGIN PRIVATE KEY-----\n" + b64.encodeToString(kp.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
        String pub = java.util.Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
        var signer = new ReleaseSigner(priv, pub);
        assertFalse(signer.toString().contains("PRIVATE"));
        var r = new ReleaseService(ws, api, "0.0.1").withSigner(signer).release(acme, pid, null);
        assertEquals(signer.keyId(), r.keyId());
        assertEquals(16, r.keyId().length());
        assertTrue(ReleaseSigner.verify(r.zip(), r.publicSignature(), kp.getPublic()), "verifiable with the public key alone");
        assertFalse(ReleaseSigner.verify(r.zip(), r.publicSignature(), other.getPublic()), "not with another key");
        byte[] tampered = r.zip().clone();
        tampered[tampered.length / 2] ^= 1;
        assertFalse(ReleaseSigner.verify(tampered, r.publicSignature(), kp.getPublic()), "not for another archive");
        assertFalse(ReleaseSigner.verify(r.zip(), "not base64!", kp.getPublic()));
        assertNull(releases.release(acme, pid, null).publicSignature(), "unconfigured: no signature");

        String otherPub = java.util.Base64.getEncoder().encodeToString(other.getPublic().getEncoded());
        var mismatch = assertThrows(IllegalArgumentException.class, () -> new ReleaseSigner(priv, otherPub));
        assertFalse(mismatch.getMessage().contains(java.util.Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded())));
        assertThrows(IllegalArgumentException.class, () -> new ReleaseSigner("garbage", pub));
        assertThrows(IllegalArgumentException.class, () -> new ReleaseSigner(priv, "garbage"));
    }

    @Test
    void aReleaseIsBuiltFromPublishedVersionsAndCarriesOnlyWhatItNeeds() throws Exception {
        String pid = project();
        // a newer draft of the process exists: the release must use the published one and say so
        var changed = new LinkedHashMap<>(process("orders"));
        changed.put("name", "orders v2");
        api.saveDraft(acme, DefinitionKind.PROCESS, "orders", inProject(changed, pid), api.getDraft(acme, DefinitionKind.PROCESS, "orders").revision());
        var r = releases.release(acme, pid, Map.of("groupId", "com.shop"));
        assertEquals("shop-orders-1.0.0.zip", r.filename());
        var plan = r.plan();
        assertEquals(List.of("orders"), plan.processes());
        assertEquals(List.of("wayang.bpmn.control-flow", "wayang.dmn.decision", "wayang.service.connector"), plan.components());
        assertEquals(List.of("slack"), plan.connectors());
        assertEquals(List.of("SLACK", "trigger.hook1"), plan.requiredSecrets(), "the webhook's shared secret is supplied by the environment");
        assertEquals(List.of("CHANNEL"), plan.requiredConfig());
        assertEquals("SERVICE", plan.target());
        assertFalse(plan.bundleSha256().isEmpty());
        Map<String, String> files = unzip(r.zip());
        String bundle = files.get("src/main/resources/wayang/bundle.json");
        assertTrue(bundle.contains("#orders"), "the setting the workflow uses is carried");
        assertFalse(bundle.contains("nope") || bundle.contains("UNUSED"), "a setting nothing refers to is not");
        assertFalse(bundle.contains("REGION") || bundle.contains("\"eu\""), "nor tenant settings that nothing refers to");
        assertTrue(bundle.contains("poll1") && bundle.contains("hook1"), "enabled triggers are part of a release");
        assertFalse(bundle.contains("off1"), "a switched-off trigger is not");
        assertFalse(bundle.contains("secretHash"), "no hash of the design-time webhook secret");
        Map<?, ?> exportedWorkspace = (Map<?, ?>) tech.kayys.wayang.runtime.json.Json.read(bundle);
        assertFalse(exportedWorkspace.containsKey("studio"), "editor-only project metadata is not carried");
        Map<?, ?> provenance = (Map<?, ?>) exportedWorkspace.get("provenance");
        assertFalse(provenance.containsKey("sourceTenantId"),
                "tenant identity must not be embedded in a distributable release");
        assertFalse(provenance.containsKey("sourceProjectId"),
                "project identity must not be embedded in a distributable release");
        List<?> exportedDefinitions = (List<?>) exportedWorkspace.get("definitions");
        assertTrue(exportedDefinitions.stream().allMatch(raw -> raw instanceof Map<?, ?> definition
                && definition.get("document") instanceof Map<?, ?> document && !document.containsKey("studio")),
                "published executable definitions do not carry Studio project metadata");
        assertTrue(bundle.contains("unpublished changes") && bundle.contains("orders"), "the newer draft is reported");
        assertTrue(files.get("pom.xml").contains("<groupId>com.shop</groupId>"));
        assertTrue(files.get("pom.xml").contains("wayang-connectors"));
        assertTrue(files.containsKey("src/main/java/com/example/shoporders/App.java"), files.keySet().toString());
        assertFalse(bundle.contains("xoxb"), "no secret value, only the reference");
        assertTrue(bundle.contains("${secret:SLACK}"));
    }

    @Test
    void releaseResolvesTrustedBpmnNodeAndPackProvenanceWithoutLeakingSourceIdentity() throws Exception {
        String pid = project();
        var release = releases.release(acme, pid, null);
        Map<String, String> files = unzip(release.zip());
        @SuppressWarnings("unchecked")
        Map<String, Object> bundle = (Map<String, Object>) tech.kayys.wayang.runtime.json.Json.read(
                files.get("src/main/resources/wayang/bundle.json"));
        @SuppressWarnings("unchecked")
        Map<String, Object> provenance = (Map<String, Object>) bundle.get("provenance");
        assertEquals("resolved", provenance.get("inventoryStatus"));
        List<?> packs = (List<?>) provenance.get("capabilityPacks");
        assertTrue(packs.stream().anyMatch(p -> "wayang-bpmn".equals(((Map<?, ?>) p).get("id"))));
        List<?> nodes = (List<?>) provenance.get("nodeDescriptors");
        assertTrue(nodes.stream().anyMatch(n -> "wayang.bpmn/service-task".equals(((Map<?, ?>) n).get("typeId"))));
        Map<?, ?> processRequirement = (Map<?, ?>) ((List<?>) provenance.get("definitionRequirements")).stream()
                .filter(item -> "PROCESS:orders".equals(((Map<?, ?>) item).get("selector"))).findFirst().orElseThrow();
        assertTrue(((List<?>) processRequirement.get("nodeTypeIds")).contains("wayang.bpmn/service-task"));
        assertFalse(provenance.containsKey("sourceTenantId"));
        assertFalse(provenance.containsKey("sourceProjectId"));

        @SuppressWarnings("unchecked")
        Map<String, Object> manifest = (Map<String, Object>) tech.kayys.wayang.runtime.json.Json.read(
                files.get("src/main/resources/wayang/release-manifest.json"));
        Map<?, ?> source = (Map<?, ?>) manifest.get("source");
        Map<?, ?> manifestProvenance = (Map<?, ?>) source.get("provenance");
        assertFalse(manifestProvenance.containsKey("sourceTenantId"));
        assertFalse(manifestProvenance.containsKey("sourceProjectId"));
        assertTrue(((List<?>) manifest.get("resolvedComponents")).contains("wayang.bpmn.control-flow"));
    }

    @Test
    void aDraftIdenticalToThePublishedVersionIsNotReportedAsAChange() throws Exception {
        String pid = project();
        assertFalse(unzip(releases.release(acme, pid, null).zip()).get("src/main/resources/wayang/bundle.json").contains("unpublished changes"));
    }

    @Test
    void theReleaseUsesThePublishedVersionNotTheDraft() throws Exception {
        String pid = project();
        api.saveDraft(acme, DefinitionKind.DECISION, "risk", inProject(decision("DRAFT-ONLY"), pid), api.getDraft(acme, DefinitionKind.DECISION, "risk").revision());
        var r = releases.release(acme, pid, null);
        assertFalse(unzip(r.zip()).get("src/main/resources/wayang/bundle.json").contains("DRAFT-ONLY"));
        api.publish(acme, DefinitionKind.DECISION, "risk");
        assertTrue(unzip(releases.release(acme, pid, null).zip()).get("src/main/resources/wayang/bundle.json").contains("DRAFT-ONLY"));
    }

    @Test
    void aDefinitionThatWasNeverPublishedStopsTheReleaseAndIsNamed() {
        String pid = project();
        api.saveDraft(acme, DefinitionKind.PROCESS, "second", inProject(process("second"), pid), null);
        var e = assertThrows(ApiException.class, () -> releases.release(acme, pid, null));
        assertTrue(e.getMessage().contains("Publish them first"));
        assertEquals(List.of("process second"), e.details());
    }

    @Test
    void thePlanDoesNotBuildAnythingAndOptionsAreValidated() {
        String pid = project();
        var plan = releases.plan(acme, pid, Map.of("target", "standalone", "artifactId", "my-app", "version", "2.0.0"));
        assertEquals("STANDALONE", plan.target());
        assertEquals("my-app", plan.artifactId());
        assertTrue(plan.files().contains("pom.xml") && !plan.files().contains("deploy/kubernetes.yaml"));
        assertTrue(plan.files().contains("src/main/resources/wayang/component-lock.json"));
        assertTrue(plan.dependencyGraph().containsKey("definitions"));
        assertTrue(plan.dependencyGraph().containsKey("components"));
        assertTrue(plan.dependencyGraph().containsKey("edges"));
        assertTrue(plan.dependencyGraph().containsKey("references"));
        assertTrue(plan.dependencyGraph().containsKey("externalReferences"));
        assertTrue(plan.dependencyGraph().containsKey("componentLockSha256"));
        assertThrows(ApiException.class, () -> releases.plan(acme, pid, Map.of("groupId", "Not Valid")));
        assertThrows(ApiException.class, () -> releases.plan(acme, pid, Map.of("target", "LAMBDA")));
        assertThrows(ApiException.class, () -> releases.plan(acme, pid, Map.of("package", "com.class")));
    }

    @Test
    void permissionsAndTenantsAreRespected() {
        String pid = project();
        assertDoesNotThrow(() -> releases.plan(viewer, pid, null));
        assertThrows(ApiException.class, () -> releases.plan(other, pid, null), "another tenant has no such project");
        assertThrows(ApiException.class, () -> releases.plan(acme, "no-such-project", null));
        assertThrows(ApiException.class, () -> releases.plan(null, pid, null));
    }


    @Test
    void explicitAgentPackageDependenciesAreLockedIntoTheGeneratedRelease() throws Exception {
        String pid = project();
        var draft = new LinkedHashMap<>(api.getDraft(acme, DefinitionKind.PROCESS, "orders").document());
        draft.put("agentPackageDependencies", List.of(Map.of(
                "alias", "classifier",
                "installationId", "classifier-install",
                "packageId", "acme:classifier",
                "versionRange", "^1.0",
                "interfaceId", "classifier.invoke.v1")));
        api.saveDraft(acme, DefinitionKind.PROCESS, "orders", draft,
                api.getDraft(acme, DefinitionKind.PROCESS, "orders").revision());
        api.publish(acme, DefinitionKind.PROCESS, "orders");

        String digest = "a".repeat(64);
        Instant installedAt = clock.instant();
        var receipt = new InstalledAgent.VerificationReceipt("acme:publisher", "release-key",
                "b".repeat(64), "c".repeat(64), installedAt);
        var installed = new InstalledAgent("acme", pid, "classifier-install",
                AgentPackageLock.create("acme:classifier", "1.2.0", digest, List.of()),
                Map.of(), List.of(), installedAt, installedAt, receipt);
        var installedStore = new InstalledAgentStore.InMemory();
        installedStore.save(installed);
        var catalog = new AgentPackageArtifactCatalog() {
            @Override public ArtifactReference register(ArtifactReference artifact) { return artifact; }
            @Override public java.util.Optional<ArtifactReference> find(String packageId, String version) {
                return packageId.equals("acme:classifier") && version.equals("1.2.0")
                        ? java.util.Optional.of(new ArtifactReference(packageId, version, digest))
                        : java.util.Optional.empty();
            }
            @Override public void retain(String ownerType, String ownerId, String packageId, String version) { }
            @Override public int releaseOwner(String ownerType, String ownerId) { return 0; }
            @Override public List<ArtifactReference> findUnreferenced(int limit) { return List.of(); }
            @Override public List<ArtifactReference> findUnreferencedBefore(Instant before, int limit) { return List.of(); }
            @Override public java.util.Optional<DigestLifecycle> findDigestLifecycle(String sha256) { return java.util.Optional.empty(); }
        };
        var records = new ReleaseRecordStore.InMemory();
        var service = new ReleaseService(ws, api, "0.0.1")
                .withAgentPackageDependencyResolution(installedStore, catalog, agent -> true)
                .withReleaseRecordStore(records);

        var release = service.release(acme, pid, null);
        var record = records.get(acme.tenantId(), pid, release.releaseId()).orElseThrow();
        assertNotNull(record.agentPackageLockSha256());
        assertEquals(1, records.references(acme.tenantId(), pid, release.releaseId()).size());
        assertEquals("acme:classifier", records.references(acme.tenantId(), pid, release.releaseId()).get(0).packageId());
        Map<String, String> files = unzip(release.zip());
        assertTrue(files.containsKey("src/main/resources/wayang/agent-packages.lock.json"));
        String packageLock = files.get("src/main/resources/wayang/agent-packages.lock.json");
        assertTrue(packageLock.contains("acme:classifier"));
        assertTrue(packageLock.contains("classifier.invoke.v1"));
        assertTrue(packageLock.contains(digest));
        assertTrue(files.get("src/main/resources/wayang/bundle.json").contains("agentPackageLock"));
        assertTrue(files.get("src/main/resources/wayang/release.json").contains("agentPackageLockSha256"));
        assertTrue(files.containsKey("src/main/resources/wayang/artifact-lock.json"),
                "the existing Maven artifact lock remains present");
    }

    @Test
    void declaredAgentPackageDependenciesFailClosedWhenReleaseResolutionIsNotConfigured() {
        String pid = project();
        var draft = new LinkedHashMap<>(api.getDraft(acme, DefinitionKind.PROCESS, "orders").document());
        draft.put("agentPackageDependencies", List.of(Map.of(
                "alias", "classifier", "installationId", "missing-install",
                "packageId", "acme:classifier", "versionRange", "^1.0",
                "interfaceId", "classifier.invoke.v1")));
        api.saveDraft(acme, DefinitionKind.PROCESS, "orders", draft,
                api.getDraft(acme, DefinitionKind.PROCESS, "orders").revision());
        api.publish(acme, DefinitionKind.PROCESS, "orders");
        var failure = assertThrows(ApiException.class, () -> releases.release(acme, pid, null));
        assertTrue(failure.getMessage().contains("not configured"));
    }




    @Test
    void releaseArchiveCanBeDownloadedUntilRetirement() {
        String pid = project();
        var records = new ReleaseRecordStore.InMemory();
        var archives = new ReleaseArchiveStore.InMemory(32L * 1024 * 1024);
        var service = new ReleaseService(ws, api, "0.0.1")
                .withReleaseRecordStore(records)
                .withReleaseArchiveStore(archives);

        var release = service.release(acme, pid, null);
        var downloaded = service.download(acme, pid, release.releaseId());
        assertArrayEquals(release.zip(), downloaded.zip());
        assertEquals(release.sha256(), downloaded.sha256());
        assertEquals(release.filename(), downloaded.filename());
        assertEquals(release.releaseId(), downloaded.releaseId());

        service.retire(acme, pid, release.releaseId());
        assertThrows(ApiException.class, () -> service.download(acme, pid, release.releaseId()),
                "retired releases are not downloadable even though the immutable blob remains stored");
    }

    @Test
    void releaseHistoryIsScopedAndRetirementIsPermanentAndPermissionChecked() {
        String pid = project();
        var records = new ReleaseRecordStore.InMemory();
        var service = new ReleaseService(ws, api, "0.0.1").withReleaseRecordStore(records);
        var release = service.release(acme, pid, null);

        var history = service.history(acme, pid, 20);
        assertEquals(1, history.size());
        assertEquals(release.releaseId(), history.get(0).record().releaseId());
        assertFalse(history.get(0).retired());

        assertThrows(ApiException.class, () -> service.retire(viewer, pid, release.releaseId()));
        var retired = service.retire(acme, pid, release.releaseId());
        assertTrue(retired.retired());
        assertEquals("ann", retired.retiredBy());
        assertEquals(release.releaseId(), retired.record().releaseId());

        var repeated = service.retire(acme, pid, release.releaseId());
        assertEquals(retired, repeated, "retirement is idempotent and preserves the first actor/time");
        assertTrue(service.history(acme, pid, 20).get(0).retired());
        assertThrows(IllegalStateException.class, () -> records.save(retired.record(), List.of()),
                "a retired release cannot be persisted again");
        assertThrows(ApiException.class, () -> service.history(other, pid, 20),
                "another tenant cannot see the project's release history");
        assertThrows(ApiException.class, () -> service.retire(acme, pid, "missing-release"));
    }

    @Test
    void releaseRecordsArePersistedOnlyForReleaseNotPlan() {
        String pid = project();
        var records = new ReleaseRecordStore.InMemory();
        var service = new ReleaseService(ws, api, "0.0.1").withReleaseRecordStore(records);

        var plan = service.plan(acme, pid, null);
        assertEquals(0, records.size(), "planning must remain side-effect free");

        var release = service.release(acme, pid, null);
        var record = records.get(acme.tenantId(), pid, release.releaseId()).orElseThrow();
        assertEquals(release.releaseId(), record.releaseId());
        assertEquals(release.plan().artifactId(), record.artifactId());
        assertEquals(release.plan().version(), record.version());
        assertEquals(release.plan().bundleSha256(), record.sourceBundleSha256());
        assertEquals(release.sha256(), record.zipSha256());
        assertEquals("ann", record.createdBy());
        assertEquals(64, record.mavenArtifactLockSha256().length());
        assertNull(record.agentPackageLockSha256());
        assertEquals(1, records.size());
    }

    @Test
    void defaultArtifactNamesAreSafe() {
        assertEquals("shop-orders", ReleaseService.defaultArtifact("Shop Orders!"));
        assertEquals("release", ReleaseService.defaultArtifact("!!!"));
        assertEquals("release", ReleaseService.defaultArtifact(null));
        assertTrue(ReleaseService.defaultArtifact("x".repeat(200)).length() <= 60);
        assertEquals("a-b", ReleaseService.defaultArtifact("  A / B  "));
    }
}
