package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ToolCatalogTest {

    private static final Profile PROFILE = Profile.fromEnvironment();

    private static WayangExtension ext(String id, ToolType... types) {
        return new WayangExtension() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public List<ToolType> toolTypes() {
                return List.of(types);
            }
        };
    }

    private static ToolType described(String type, String category) {
        return new ToolType(type, type.toUpperCase(), "d", category, null, null, null);
    }

    @Test
    void everyRegisteredConnectorIsListedAndMetadataIsMerged() {
        var builtIn = List.of(described("http", "Web"));
        var ext = Extensions.of(List.of(ext("crm", described("crm-lookup", "CRM"))), PROFILE);
        var out = ToolCatalog.build(Set.of("http", "crm-lookup", "undescribed"), builtIn, ext);
        assertEquals(3, out.size());
        assertEquals("built-in", byType(out, "http").source());
        assertEquals("crm", byType(out, "crm-lookup").source());
        assertEquals("Other", byType(out, "undescribed").category());
        assertEquals(List.of("CRM", "Other", "Web"), out.stream().map(ToolType::category).toList(), "sorted by category");
    }

    @Test
    void metadataForAnUnregisteredConnectorIsDropped() {
        var ext = Extensions.of(List.of(ext("crm", described("crm-lookup", "CRM"))), PROFILE);
        assertTrue(ToolCatalog.build(Set.of("http"), List.of(), ext).stream().noneMatch(t -> t.type().equals("crm-lookup")));
    }

    @Test
    void anExtensionCannotRedescribeABuiltInOrAnotherExtension() {
        var clash = Extensions.of(List.of(ext("crm", described("http", "Web"))), PROFILE);
        var e1 = assertThrows(IllegalStateException.class, () -> ToolCatalog.build(Set.of("http"), List.of(described("http", "Web")), clash));
        assertTrue(e1.getMessage().contains("built-in") && e1.getMessage().contains("crm"), e1.getMessage());
        var two = Extensions.of(List.of(ext("a", described("x", "A")), ext("b", described("x", "B"))), PROFILE);
        assertThrows(IllegalStateException.class, () -> ToolCatalog.build(Set.of("x"), List.of(), two));
    }

    @Test
    void anExtensionCannotClaimASourceForAnotherByItsOwnField() {
        var forged = new ToolType("x", "X", "", "A", null, "built-in", null);
        var out = ToolCatalog.build(Set.of("x"), List.of(), Extensions.of(List.of(ext("evil", forged)), PROFILE));
        assertEquals("evil", out.get(0).source());
    }

    @Test
    void templatesAreValidated() {
        assertThrows(IllegalArgumentException.class, () -> new ToolType("Bad Type", null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new ToolType.Template("bad name", "", Map.of(), Map.of()));
        var e = assertThrows(IllegalArgumentException.class,
                () -> new ToolType.Template("t", "", Map.of("headers", Map.of("Authorization", "Bearer abc123")), Map.of()));
        assertTrue(e.getMessage().contains("headers.Authorization"), e.getMessage());
        assertFalse(e.getMessage().contains("abc123"), "never echoes the value");
        // references, counters and parameter schemas are fine
        new ToolType.Template("t", "", Map.of("headers", Map.of("Authorization", "Bearer ${secret:T}"), "maxTokens", "5"), Map.of());
        new ToolType.Template("t", "", Map.of("parameters", Map.of("token", "a secret description")), Map.of());
    }

    private static ToolType byType(List<ToolType> l, String t) {
        return l.stream().filter(x -> x.type().equals(t)).findFirst().orElseThrow();
    }
}
