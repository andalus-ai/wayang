package tech.kayys.wayang.integration.spi.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class IntegrationArtifactTest {
    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Test
    void acceptsArtifactWithMatchingDigest() {
        String json = "{\"routes\":[]}";
        var artifact = new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1, digest(json), json);
        assertEquals("orders", artifact.integrationId());
        assertEquals(1, artifact.schemaVersion());
    }

    @Test
    void rejectsInvalidDigest() {
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1, "bad", "{}"));
    }

    @Test
    void rejectsDigestThatDoesNotMatchDefinition() {
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1, digest("other"), "{}"));
    }

    @Test
    void rejectsMissingDefinition() {
        assertThrows(NullPointerException.class,
                () -> new IntegrationArtifact("orders", "tenant-a", "1.0.0", 1, digest("{}"), null));
    }
}
