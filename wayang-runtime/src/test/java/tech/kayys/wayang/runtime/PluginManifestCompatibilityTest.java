package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.json.Json;

/**
 * Characterization tests for the existing JVM plugin manifest contract.
 *
 * These tests intentionally pin the v1 schema and Java record shape before
 * introducing typed contributions. They do not claim that the runtime parses
 * or validates manifest JSON against the JSON Schema.
 */
class PluginManifestCompatibilityTest {

    @Test
    void preservesTheExistingJavaRecordShapeAndConstructor() {
        assertEquals(List.of(
                "id",
                "version",
                "apiVersion",
                "publisher",
                "runtimeCompatibility",
                "components",
                "dependencies",
                "permissions",
                "license"),
                Arrays.stream(PluginManifest.class.getRecordComponents())
                        .map(component -> component.getName())
                        .toList());

        PluginManifest manifest = new PluginManifest(
                "wayang.plugin.legacy",
                "1.2.3",
                "1.0",
                "example.publisher",
                ">=1.0.0 <2.0.0",
                List.of(new PluginManifest.ProvidedComponent("wayang.component.legacy", "1.2.3")),
                null,
                null,
                null);

        assertEquals("wayang.plugin.legacy", manifest.id());
        assertEquals(List.of(new PluginManifest.ProvidedComponent("wayang.component.legacy", "1.2.3")),
                manifest.components());
        assertEquals(List.of(), manifest.dependencies());
        assertEquals(Set.of(), manifest.permissions());
        assertNull(manifest.license());
        assertThrows(UnsupportedOperationException.class,
                () -> manifest.components().add(new PluginManifest.ProvidedComponent(
                        "wayang.component.other", "1.0.0")));
    }

    @Test
    void pinsTheV1JsonSchemaIdentityAndRequiredComponentInventory() throws IOException {
        String schemaJson;
        try (InputStream stream = getClass().getResourceAsStream(
                "/schema/wayang-plugin-manifest.schema.json")) {
            assertNotNull(stream, "The v1 plugin manifest schema must remain on the runtime classpath");
            schemaJson = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        Map<String, Object> schema = object(Json.read(schemaJson));
        assertEquals("https://json-schema.org/draft/2020-12/schema", schema.get("$schema"));
        assertEquals("https://wayang.ai/schemas/plugin-manifest-1.0.json", schema.get("$id"));
        assertEquals(Boolean.FALSE, schema.get("additionalProperties"));
        assertEquals(List.of("apiVersion", "kind", "metadata", "spec"), schema.get("required"));

        Map<String, Object> properties = object(schema.get("properties"));
        Map<String, Object> specSchema = object(properties.get("spec"));
        Map<String, Object> specProperties = object(specSchema.get("properties"));
        Map<String, Object> provides = object(specProperties.get("provides"));
        Map<String, Object> componentInventory = object(object(provides.get("properties")).get("components"));

        assertEquals(List.of("runtimeCompatibility", "provides"), specSchema.get("required"));
        assertEquals(List.of("components"), provides.get("required"));
        assertEquals(Boolean.FALSE, provides.get("additionalProperties"));
        assertEquals(new java.math.BigDecimal("1"), componentInventory.get("minItems"));
        assertFalse(specProperties.containsKey("contributions"),
                "The current v1 schema has no typed contribution inventory");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Object value) {
        assertTrue(value instanceof Map<?, ?>, "Expected a JSON object");
        return (Map<String, Object>) value;
    }
}
