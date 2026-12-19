package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tech.kayys.wayang.agent.AgentPackageTrustStore;

class AgentPackagePublicationRuntimeTest {
    @TempDir
    Path directory;

    @Test
    void publicationRemainsDisabledWithoutConfiguredTrust() {
        AgentPackagePublicationRuntime runtime = new AgentPackagePublicationRuntime();

        runtime.initialize(Optional.empty(), Optional.empty(), Optional.empty(), false);

        assertTrue(runtime.publicationService().isEmpty());
        assertTrue(runtime.heartbeatSchedulerIsShutdown());
    }

    @Test
    void configuredTrustRequiresJdbcDatasourceAndArtifactDirectory() throws Exception {
        AgentPackageTrustStore trustStore = trustStore();

        AgentPackagePublicationRuntime withoutDataSource = new AgentPackagePublicationRuntime();
        IllegalStateException missingDataSource = assertThrows(IllegalStateException.class,
                () -> withoutDataSource.initialize(Optional.of(trustStore), Optional.empty(),
                        Optional.of(directory.resolve("artifacts").toString()), false));
        assertTrue(missingDataSource.getMessage().contains("JDBC datasource"));
        assertTrue(withoutDataSource.heartbeatSchedulerIsShutdown());

        AgentPackagePublicationRuntime withoutDirectory = new AgentPackagePublicationRuntime();
        IllegalStateException missingDirectory = assertThrows(IllegalStateException.class,
                () -> withoutDirectory.initialize(Optional.of(trustStore), Optional.of(dataSource()),
                        Optional.empty(), false));
        assertTrue(missingDirectory.getMessage().contains("artifact-directory"));
        assertTrue(withoutDirectory.heartbeatSchedulerIsShutdown());
    }

    @Test
    void composesPublicationServiceAndStopsOwnedHeartbeatScheduler() throws Exception {
        AgentPackagePublicationRuntime runtime = new AgentPackagePublicationRuntime();

        runtime.initialize(Optional.of(trustStore()), Optional.of(dataSource()),
                Optional.of(directory.resolve("artifacts").toString()), false);

        assertTrue(runtime.publicationService().isPresent());
        assertFalse(runtime.heartbeatSchedulerIsShutdown());

        runtime.shutdown();

        assertTrue(runtime.heartbeatSchedulerIsShutdown());
    }

    private AgentPackageTrustStore trustStore() throws Exception {
        var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Path file = directory.resolve("publisher-trust-" + System.nanoTime() + ".txt");
        Files.writeString(file, "acme:publisher|release-1|"
                + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded())
                + "|acme:|2026-01-01T00:00:00Z|2027-01-01T00:00:00Z|false\n");
        return AgentPackageTrustConfiguration.loadConfigured(Optional.of(file.toString())).orElseThrow();
    }

    private static DataSource dataSource() {
        return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
                new Class<?>[] { DataSource.class },
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException("No database operation expected in composition test");
                });
    }
}
