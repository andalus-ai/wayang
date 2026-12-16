package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentPackageTrustConfigurationTest {
    @TempDir
    Path directory;

    @Test
    void absentConfigurationDoesNotCreateATrustStore() {
        assertTrue(AgentPackageTrustConfiguration.loadConfigured(Optional.empty()).isEmpty());
    }

    @Test
    void explicitlyConfiguredTrustFileIsLoaded() throws Exception {
        var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Path file = directory.resolve("publisher-trust.txt");
        Files.writeString(file, "acme:publisher|release-1|"
                + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded())
                + "|acme:|2026-01-01T00:00:00Z|2027-01-01T00:00:00Z|false\n");

        var loaded = AgentPackageTrustConfiguration.loadConfigured(Optional.of(file.toString()));

        assertTrue(loaded.isPresent());
        assertTrue(loaded.orElseThrow().find("acme:publisher", "release-1").isPresent());
    }

    @Test
    void blankOrInvalidConfiguredPathFailsClosed() {
        assertThrows(IllegalStateException.class,
                () -> AgentPackageTrustConfiguration.loadConfigured(Optional.of("  ")));
        assertThrows(IllegalStateException.class,
                () -> AgentPackageTrustConfiguration.loadConfigured(Optional.of(directory.resolve("missing").toString())));
    }
}
