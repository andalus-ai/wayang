package tech.kayys.wayang.rest;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;

import javax.sql.DataSource;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.agent.AgentPackageArtifactPublisher;
import tech.kayys.wayang.agent.AgentPackageArtifactVerifier;
import tech.kayys.wayang.agent.AgentPackagePublicationService;
import tech.kayys.wayang.agent.FileSystemAgentPackageArtifactStore;
import tech.kayys.wayang.store.jdbc.JdbcAgentPackageArtifactCatalog;
import tech.kayys.wayang.store.jdbc.JdbcSchema;

/**
 * REST-host composition root for the optional Agent Package publication use case.
 *
 * <p>The framework-neutral publication API remains in wayang-agent. This adapter only assembles
 * it when the operator has explicitly configured publisher trust, a JDBC datasource and a
 * persistent artifact directory. It owns the heartbeat scheduler it supplies to the publisher.</p>
 */
@ApplicationScoped
public class AgentPackagePublicationRuntime {
    @Inject
    AgentPackageTrustConfiguration trustConfiguration;

    @Inject
    Instance<DataSource> dataSources;

    @ConfigProperty(name = "wayang.agent-packages.artifact-directory")
    Optional<String> artifactDirectory;

    @ConfigProperty(name = "wayang.jdbc.init-schema", defaultValue = "true")
    boolean initializeSchema;

    private volatile Optional<AgentPackagePublicationService> publicationService = Optional.empty();
    private ScheduledExecutorService heartbeatScheduler;

    @PostConstruct
    void initialize() {
        Optional<tech.kayys.wayang.agent.AgentPackageTrustStore> trustStore = trustConfiguration.trustStore();
        if (trustStore.isEmpty()) {
            publicationService = Optional.empty();
            return;
        }
        initialize(trustStore,
                dataSources.isResolvable() ? Optional.of(dataSources.get()) : Optional.empty(),
                artifactDirectory, initializeSchema);
    }

    void initialize(Optional<tech.kayys.wayang.agent.AgentPackageTrustStore> trustStore,
            Optional<DataSource> configuredDataSource, Optional<String> configuredArtifactDirectory,
            boolean applySchema) {
        if (trustStore.isEmpty()) {
            publicationService = Optional.empty();
            return;
        }
        DataSource dataSource = configuredDataSource.orElseThrow(() -> new IllegalStateException(
                "Agent Package publication requires a configured JDBC datasource"));
        String configuredDirectory = configuredArtifactDirectory.orElseThrow(() -> new IllegalStateException(
                "Agent Package publication requires wayang.agent-packages.artifact-directory"));
        if (configuredDirectory.isBlank()) {
            throw new IllegalStateException("wayang.agent-packages.artifact-directory must not be blank");
        }
        Path artifactPath = Path.of(configuredDirectory.strip());
        if (applySchema) {
            JdbcSchema.apply(dataSource);
        }

        ThreadFactory threadFactory = task -> {
            Thread thread = new Thread(task, "wayang-agent-package-publication-heartbeat");
            thread.setDaemon(true);
            return thread;
        };
        heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(threadFactory);
        try {
            var publisher = new AgentPackageArtifactPublisher(
                    new FileSystemAgentPackageArtifactStore(artifactPath),
                    new JdbcAgentPackageArtifactCatalog(dataSource),
                    AgentPackageArtifactPublisher.DEFAULT_RESERVATION_LEASE,
                    heartbeatScheduler);
            publicationService = Optional.of(new AgentPackagePublicationService(
                    new AgentPackageArtifactVerifier(trustStore.orElseThrow()), publisher));
        } catch (RuntimeException failure) {
            heartbeatScheduler.shutdownNow();
            heartbeatScheduler = null;
            throw failure;
        }
    }

    boolean heartbeatSchedulerIsShutdown() {
        return heartbeatScheduler == null || heartbeatScheduler.isShutdown();
    }

    /** Empty unless the operator explicitly enabled publisher trust and supplied durable storage. */
    public Optional<AgentPackagePublicationService> publicationService() {
        return publicationService;
    }

    @PreDestroy
    void shutdown() {
        ScheduledExecutorService scheduler = heartbeatScheduler;
        heartbeatScheduler = null;
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }
}
