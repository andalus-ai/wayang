package tech.kayys.wayang.adapter.andalus;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.api.definition.StoredDefinition;

class AgentDefinitionRevisionResolverTest {

    @Test
    void portableRuntimeRevisionPreservesTheExactHostCoordinate() {
        DefinitionStore.InMemory store = new DefinitionStore.InMemory();
        StoredDefinition published = publish(store, "tenant-a", "assistant", "A");
        AgentDefinitionRevisionResolver resolver = new AgentDefinitionRevisionResolver(store);
        var reference = resolver.capture(published);

        var runtimeRevision = AgentDefinitionRevisionResolver.toRuntimeRevision(reference);

        assertEquals("wayang", runtimeRevision.hostNamespace());
        assertEquals("tenant-a", runtimeRevision.tenantId());
        assertEquals("AGENT", runtimeRevision.definitionKind());
        assertEquals("assistant", runtimeRevision.definitionId());
        assertEquals(reference.publishedVersion(), runtimeRevision.publishedVersion());
        assertEquals(reference.documentSha256(), runtimeRevision.documentSha256());
        assertEquals(reference.mapperCompatibilityVersion(), runtimeRevision.mapperCompatibilityVersion());
    }

    @Test
    void recoveryResolvesCapturedVersionAfterNewerVersionIsPublished() {
        DefinitionStore.InMemory store = new DefinitionStore.InMemory();
        StoredDefinition revisionA = publish(store, "tenant-a", "assistant", "A");
        AgentDefinitionRevisionResolver resolver = new AgentDefinitionRevisionResolver(store);
        var referenceA = resolver.capture(revisionA);

        publish(store, "tenant-a", "assistant", "B");

        var resolved = resolver.resolve(referenceA);
        assertEquals("assistant", resolved.definition().identity().id());
        assertEquals("Prompt A", resolved.spec().systemPrompt());
        assertEquals(1, resolved.revision().publishedVersion());
    }

    @Test
    void sameDefinitionIdInAnotherTenantCannotSatisfyReference() {
        DefinitionStore.InMemory store = new DefinitionStore.InMemory();
        StoredDefinition revisionA = publish(store, "tenant-a", "assistant", "A");
        var reference = new AgentDefinitionRevisionResolver(store).capture(revisionA);
        publish(store, "tenant-b", "assistant", "B");

        assertThrows(AgentDefinitionRevisionResolver.RevisionResolutionException.class,
                () -> new AgentDefinitionRevisionResolver(store).resolve(
                        new AgentDefinitionRevisionResolver.RevisionReference(
                                reference.hostNamespace(), "tenant-b", reference.kind(), reference.definitionId(),
                                reference.publishedVersion(), reference.documentSha256(), reference.mapperCompatibilityVersion())));
    }

    @Test
    void missingVersionFailsClosed() {
        DefinitionStore.InMemory store = new DefinitionStore.InMemory();
        StoredDefinition revisionA = publish(store, "tenant-a", "assistant", "A");
        var reference = new AgentDefinitionRevisionResolver(store).capture(revisionA);
        var missing = new AgentDefinitionRevisionResolver.RevisionReference(
                reference.hostNamespace(), reference.tenantId(), reference.kind(), reference.definitionId(),
                99, reference.documentSha256(), reference.mapperCompatibilityVersion());

        assertThrows(AgentDefinitionRevisionResolver.RevisionResolutionException.class,
                () -> new AgentDefinitionRevisionResolver(store).resolve(missing));
    }

    @Test
    void digestMismatchFailsClosed() {
        DefinitionStore.InMemory store = new DefinitionStore.InMemory();
        StoredDefinition revisionA = publish(store, "tenant-a", "assistant", "A");
        var reference = new AgentDefinitionRevisionResolver(store).capture(revisionA);
        var forged = new AgentDefinitionRevisionResolver.RevisionReference(
                reference.hostNamespace(), reference.tenantId(), reference.kind(), reference.definitionId(),
                reference.publishedVersion(), "0".repeat(64), reference.mapperCompatibilityVersion());

        assertThrows(AgentDefinitionRevisionResolver.RevisionResolutionException.class,
                () -> new AgentDefinitionRevisionResolver(store).resolve(forged));
    }

    @Test
    void unsupportedMapperVersionFailsClosed() {
        DefinitionStore.InMemory store = new DefinitionStore.InMemory();
        StoredDefinition revisionA = publish(store, "tenant-a", "assistant", "A");
        var reference = new AgentDefinitionRevisionResolver(store).capture(revisionA);
        var unsupported = new AgentDefinitionRevisionResolver.RevisionReference(
                reference.hostNamespace(), reference.tenantId(), reference.kind(), reference.definitionId(),
                reference.publishedVersion(), reference.documentSha256(), 2);

        assertThrows(AgentDefinitionRevisionResolver.RevisionResolutionException.class,
                () -> new AgentDefinitionRevisionResolver(store).resolve(unsupported));
    }

    @Test
    void canonicalDigestDoesNotDependOnObjectKeyInsertionOrder() {
        Map<String, Object> first = new LinkedHashMap<>();
        first.put("name", "Assistant");
        first.put("id", "assistant");
        first.put("nested", Map.of("z", 1, "a", 2));

        Map<String, Object> second = new LinkedHashMap<>();
        second.put("nested", Map.of("a", 2, "z", 1));
        second.put("id", "assistant");
        second.put("name", "Assistant");

        assertEquals(AgentDefinitionRevisionResolver.canonicalJson(first),
                AgentDefinitionRevisionResolver.canonicalJson(second));
    }

    private static StoredDefinition publish(DefinitionStore store, String tenant, String id, String prompt) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("id", id);
        document.put("name", "Assistant");
        document.put("model", "openai/gpt-4o");
        document.put("systemPrompt", "Prompt " + prompt);
        document.put("maxSteps", 8);
        document.put("timeoutSeconds", 60);
        document.put("tools", List.of());
        document.put("options", Map.of());
        Long expectedRevision = store.getDraft(tenant, DefinitionKind.AGENT, id)
                .map(StoredDefinition::revision).orElse(null);
        store.putDraft(tenant, DefinitionKind.AGENT, id, document, expectedRevision, "test",
                Instant.parse("2026-12-20T00:00:00Z"));
        return store.publish(tenant, DefinitionKind.AGENT, id, "test", Instant.parse("2026-12-20T00:00:01Z"));
    }
}
