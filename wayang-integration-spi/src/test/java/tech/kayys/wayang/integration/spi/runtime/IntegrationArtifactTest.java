package tech.kayys.wayang.integration.spi.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class IntegrationArtifactTest {
    private static final String DIGEST = "a".repeat(64);
    @Test void acceptsValidArtifact() {
        var artifact = new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1, DIGEST, "{\"routes\":[]}");
        assertEquals("orders", artifact.integrationId());
        assertEquals(1, artifact.schemaVersion());
    }
    @Test void rejectsInvalidDigest() {
        assertThrows(IllegalArgumentException.class, () -> new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1, "bad", "{}"));
    }
    @Test void rejectsMissingDefinition() {
        assertThrows(NullPointerException.class, () -> new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1, DIGEST, null));
    }
}
