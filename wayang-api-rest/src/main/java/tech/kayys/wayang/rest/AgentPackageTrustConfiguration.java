package tech.kayys.wayang.rest;

import java.nio.file.Path;
import java.util.Optional;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.agent.AgentPackageTrustStore;

/**
 * Loads the optional operator-managed Agent Package publisher trust file once at host startup.
 *
 * <p>This bean deliberately does not produce {@link AgentPackageTrustStore}: callers must
 * explicitly opt in, preserving existing optional-trust semantics for unrelated services.</p>
 */
@ApplicationScoped
public class AgentPackageTrustConfiguration {
    @ConfigProperty(name = "wayang.agent-packages.publisher-trust-file")
    Optional<String> trustFile;

    private volatile Optional<AgentPackageTrustStore> trustStore = Optional.empty();

    @PostConstruct
    void initialize() {
        trustStore = loadConfigured(trustFile);
    }

    static Optional<AgentPackageTrustStore> loadConfigured(Optional<String> configuredPath) {
        if (configuredPath == null || configuredPath.isEmpty()) return Optional.empty();
        String value = configuredPath.get();
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("wayang.agent-packages.publisher-trust-file must not be blank");
        }
        try {
            return Optional.of(AgentPackageTrustFile.load(Path.of(value.strip())));
        } catch (RuntimeException e) {
            throw new IllegalStateException("Configured Agent Package publisher trust file is invalid", e);
        }
    }

    /** Empty when the operator has not explicitly configured a trust file. */
    public Optional<AgentPackageTrustStore> trustStore() {
        return trustStore;
    }
}
