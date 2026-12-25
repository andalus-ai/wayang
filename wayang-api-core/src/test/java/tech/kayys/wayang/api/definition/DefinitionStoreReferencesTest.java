package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@link DefinitionStore#referencesProject}: drafts and retained published versions, built-in and extension types, per tenant. */
class DefinitionStoreReferencesTest {

    private static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");

    private static Map<String, Object> in(String project) {
        return Map.of("id", "d", "studio", Map.of("projectId", project));
    }

    @Test
    void aPublishedVersionKeepsTheProjectAfterItsDraftMoves() {
        var store = new DefinitionStore.InMemory();
        store.putDraft("t", DefinitionKind.PROCESS, "d", in("a"), null, "u", NOW);
        assertTrue(store.referencesProject("t", "a"));
        store.publish("t", DefinitionKind.PROCESS, "d", "u", NOW);
        long revision = store.getDraft("t", DefinitionKind.PROCESS, "d").orElseThrow().revision();
        store.putDraft("t", DefinitionKind.PROCESS, "d", in("b"), revision, "u", NOW);
        assertTrue(store.referencesProject("t", "a"), "the published version still sits in a");
        assertTrue(store.referencesProject("t", "b"));
        assertFalse(store.referencesProject("t", "c"));
        assertFalse(store.referencesProject("other-tenant", "a"));
    }

    @Test
    void extensionDefinitionsCountToo() {
        var store = new DefinitionStore.InMemory();
        store.putDraft("t", "acme.example/v1", "x", in("p"), null, "u", NOW);
        assertTrue(store.referencesProject("t", "p"));
        store.publish("t", "acme.example/v1", "x", "u", NOW);
        store.deleteDraft("t", "acme.example/v1", "x");
        assertTrue(store.referencesProject("t", "p"), "the retained published extension version still sits in p");
        assertFalse(store.referencesProject("other-tenant", "p"));
    }
}
