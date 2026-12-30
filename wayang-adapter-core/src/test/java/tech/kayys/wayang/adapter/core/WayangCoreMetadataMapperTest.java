package tech.kayys.wayang.adapter.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ComponentDescriptor;
import tech.kayys.wayang.runtime.ComponentExecutionCapabilities;
import tech.kayys.wayang.runtime.ComponentExecutionMode;
import tech.kayys.wayang.runtime.ComponentStateModel;
import tech.kayys.wayang.runtime.PluginManifest;
import tech.kayys.wayang.runtime.Profile;

class WayangCoreMetadataMapperTest {
    private final WayangCoreMetadataMapper mapper = new WayangCoreMetadataMapper();

    @Test
    void projectsManifestAndPreservesWayangSpecificFields() {
        var manifest = manifest();
        var descriptor = descriptor();
        var execution = execution(ComponentStateModel.AFFINE, "session", Set.of("gpu", "media.decode"),
                Map.of("memory", "2Gi", "cpu", "2"));
        var result = mapper.map(manifest, List.of(descriptor), List.of(execution));
        var component = result.descriptor().components().get(0);

        assertEquals("acme.media", result.descriptor().id().toString());
        assertEquals("http", component.metadata().get("wayang:executor-type"));
        assertEquals("[\"MEDIA\"]", component.metadata().get("wayang:required-features"));
        assertEquals("{\"cpu\":\"2\",\"memory\":\"2Gi\"}", component.metadata().get("wayang:resource-hints"));
        assertEquals("session", component.metadata().get("wayang:affinity-key"));
        assertEquals(1, result.descriptor().dependencies().size());
        assertTrue(result.hasWarnings());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.fieldPath().endsWith("configSchema")));
    }

    @Test
    void canonicalJsonSortsMapKeysAndEscapesStrings() {
        assertEquals("{\"a\":[1,true],\"z\":\"line\\nquote\\\"\\\\\"}",
                WayangCoreMetadataMapper.json(Map.of("z", "line\nquote\"\\", "a", List.of(1, true))));
    }

    @Test
    void rejectsMissingExecutionDeclarationInsteadOfInferringFromIsolation() {
        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(manifest(), List.of(descriptor()), List.of()));
    }

    @Test
    void rejectsUnexpectedDescriptorsAndExecutionDeclarations() {
        var extra = new ComponentDescriptor("acme.media.extra", "1.2.3", ComponentDescriptor.Kind.NODE,
                "http", "", Set.of(), List.of(), ComponentDescriptor.IsolationLevel.IN_PROCESS, Set.of());
        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(manifest(), List.of(descriptor(), extra), List.of(execution())));
    }

    @Test
    void rejectsMalformedPluginApiVersion() {
        // the manifest itself refuses a malformed apiVersion, so construction is what must throw
        assertThrows(IllegalArgumentException.class, () -> new PluginManifest("acme.media", "1.2.3", "1.x", "Acme", ">=1.0 <2.0",
                List.of(new PluginManifest.ProvidedComponent("acme.media.fetch", "1.2.3")),
                List.of(), Set.of(), null));
    }


    @Test
    void canonicalJsonIsIndependentOfMapInsertionOrder() {
        var first = new java.util.LinkedHashMap<String, Object>();
        first.put("z", 1);
        first.put("a", Map.of("y", true, "b", 2));
        var second = new java.util.LinkedHashMap<String, Object>();
        second.put("a", Map.of("b", 2, "y", true));
        second.put("z", 1);

        assertEquals(WayangCoreMetadataMapper.json(first), WayangCoreMetadataMapper.json(second));
        assertEquals("{\\"a\\":{\\"b\\":2,\\"y\\":true},\\"z\\":1}",
                WayangCoreMetadataMapper.json(first));
    }

    @Test
    void canonicalJsonRejectsNonStringObjectKeys() {
        assertThrows(IllegalArgumentException.class,
                () -> WayangCoreMetadataMapper.json(Map.of(1, "numeric key")));
        var nullKey = new java.util.HashMap<Object, Object>();
        nullKey.put(null, "null key");
        assertThrows(IllegalArgumentException.class, () -> WayangCoreMetadataMapper.json(nullKey));
    }

    @Test
    void canonicalJsonRejectsNonFiniteAndUnsupportedValues() {
        assertThrows(IllegalArgumentException.class, () -> WayangCoreMetadataMapper.json(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> WayangCoreMetadataMapper.json(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> WayangCoreMetadataMapper.json(new Object()));
    }

    @Test
    void canonicalJsonSupportsPrimitiveAndObjectArrays() {
        assertEquals("[1,2,3]", WayangCoreMetadataMapper.json(new int[] {1, 2, 3}));
        assertEquals("[\\"x\\",true]", WayangCoreMetadataMapper.json(new Object[] {"x", true}));
    }

    @Test
    void rejectsDuplicateComponentDescriptors() {
        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(manifest(), List.of(descriptor(), descriptor()), List.of(execution())));
    }

    @Test
    void rejectsDuplicateExecutionDeclarations() {
        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(manifest(), List.of(descriptor()), List.of(execution(), execution())));
    }

    @Test
    void rejectsDescriptorAndExecutionVersionMismatches() {
        var wrongDescriptorVersion = new ComponentDescriptor("acme.media.fetch", "1.2.4",
                ComponentDescriptor.Kind.NODE, "http", "Fetch", Set.of(), List.of(),
                ComponentDescriptor.IsolationLevel.IN_PROCESS, Set.of());
        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(manifest(), List.of(wrongDescriptorVersion), List.of(execution())));

        var wrongExecutionVersion = new ComponentExecutionCapabilities("acme.media.fetch", "1.2.4",
                Set.of(ComponentExecutionMode.EMBEDDED), ComponentStateModel.STATELESS,
                true, true, true, null, Set.of(), Map.of());
        assertThrows(IllegalArgumentException.class,
                () -> mapper.map(manifest(), List.of(descriptor()), List.of(wrongExecutionVersion)));
    }

    @Test
    void mapsEveryExecutionModeAndStateWithoutLosingDeclaredFlags() {
        var declaration = new ComponentExecutionCapabilities("acme.media.fetch", "1.2.3",
                Set.of(ComponentExecutionMode.EMBEDDED, ComponentExecutionMode.ISOLATED_LOCAL,
                        ComponentExecutionMode.REMOTE, ComponentExecutionMode.CLOUD_NATIVE),
                ComponentStateModel.EXTERNALIZED, true, false, true, null,
                Set.of("media.decode", "gpu"), Map.of("memory", "4Gi"));
        var component = mapper.map(manifest(), List.of(descriptor()), List.of(declaration))
                .descriptor().components().get(0);

        assertEquals(Set.of(tech.kayys.wayang.core.model.ExecutionMode.EMBEDDED,
                        tech.kayys.wayang.core.model.ExecutionMode.ISOLATED_LOCAL,
                        tech.kayys.wayang.core.model.ExecutionMode.REMOTE,
                        tech.kayys.wayang.core.model.ExecutionMode.CLOUD_NATIVE),
                component.execution().supportedModes());
        assertEquals(tech.kayys.wayang.core.model.StateModel.EXTERNALIZED, component.execution().stateModel());
        assertTrue(component.execution().payloadPortable());
        assertFalse(component.execution().cancellationSupported());
        assertTrue(component.execution().idempotent());
        assertEquals("[\\"gpu\\",\\"media.decode\\"]",
                component.metadata().get("wayang:required-capabilities"));
        assertEquals("{\\"memory\\":\\"4Gi\\"}", component.metadata().get("wayang:resource-hints"));
    }

    @Test
    void preservesAllDeclaredComponentMetadataAsNamespacedValues() {
        var component = mapper.map(manifest(), List.of(descriptor()), List.of(execution()))
                .descriptor().components().get(0);

        assertEquals("media", component.metadata().get("wayang:category"));
        assertEquals("IN_PROCESS", component.metadata().get("wayang:isolation-level"));
        assertEquals("[\\"media.fetch\\"]", component.metadata().get("wayang:capabilities"));
        assertEquals("download", component.metadata().get("wayang:icon"));
        assertEquals("{\\"properties\\":{\\"url\\":{\\"type\\":\\"string\\"}},\\"type\\":\\"object\\"}",
                component.metadata().get("wayang:config-schema"));
        assertEquals("{\\"widget\\":\\"url\\"}", component.metadata().get("wayang:ui-hints"));
    }

    @Test
    void reportsProjectionGapsExplicitlyAndDoesNotInventPortsOrSchemaRefs() {
        var result = mapper.map(manifest(), List.of(descriptor()), List.of(execution()));
        var component = result.descriptor().components().get(0);

        assertTrue(component.inputs().isEmpty());
        assertTrue(component.outputs().isEmpty());
        assertNull(component.configurationSchemaRef());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.fieldPath().endsWith(".ports")));
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.fieldPath().endsWith(".configSchema")));
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.fieldPath().equals("plugin.artifactDigest")));
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.fieldPath().equals("plugin.displayName")));
    }

    private static PluginManifest manifest() {
        return new PluginManifest("acme.media", "1.2.3", "1.0", "Acme", ">=1.0 <2.0",
                List.of(new PluginManifest.ProvidedComponent("acme.media.fetch", "1.2.3")),
                List.of(new PluginManifest.Dependency("acme.common", "^2.0.0", true)),
                Set.of("media:read"), "Apache-2.0");
    }

    private static ComponentDescriptor descriptor() {
        return new ComponentDescriptor("acme.media.fetch", "1.2.3", ComponentDescriptor.Kind.NODE,
                "http", "Fetch", Set.of(tech.kayys.wayang.runtime.Profile.Feature.MEDIA), List.of(),
                ComponentDescriptor.IsolationLevel.IN_PROCESS, Set.of("media.fetch"),
                "Fetch", "media", "download",
                Map.of("type", "object", "properties", Map.of("url", Map.of("type", "string"))),
                Map.of("widget", "url"));
    }

    private static ComponentExecutionCapabilities execution() {
        return execution(ComponentStateModel.STATELESS, null, Set.of(), Map.of());
    }

    private static ComponentExecutionCapabilities execution(ComponentStateModel state, String affinity,
            Set<String> required, Map<String, String> hints) {
        return new ComponentExecutionCapabilities("acme.media.fetch", "1.2.3",
                Set.of(ComponentExecutionMode.EMBEDDED), state, true, true, true, affinity, required, hints);
    }
}
