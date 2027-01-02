package tech.kayys.wayang.integration.spi.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RuntimeConfigurationTest {
    @Test void snapshotsConfigurationProperties() {
        var source = new HashMap<>(Map.of("region", "test"));
        var configuration = new RuntimeConfiguration(source);
        source.put("region", "changed");
        assertEquals("test", configuration.properties().get("region"));
        assertThrows(UnsupportedOperationException.class, () -> configuration.properties().put("other", "value"));
    }
    @Test void rejectsBlankKeys() {
        assertThrows(IllegalArgumentException.class, () -> new RuntimeConfiguration(Map.of(" ", "value")));
    }
}
