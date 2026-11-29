package tech.kayys.wayang.rest.management;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.arc.lookup.LookupIfProperty;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tech.kayys.wayang.management.client.ManagementArtifactClient;

/**
 * Opt-in ({@code wayang.management.deployment.enabled=true}) APPLY_DEPLOYMENT handler. It also
 * needs a {@link DeploymentInstaller} bean from the host, a trusted-keys file and a state dir.
 */
@ApplicationScoped
@LookupIfProperty(name = "wayang.management.deployment.enabled", stringValue = "true")
public class ApplyDeploymentHandler implements RuntimeManagementCommandHandler {
    @ConfigProperty(name = "wayang.management.endpoint") String endpoint;
    @ConfigProperty(name = "wayang.management.deployment.trusted-keys-file") String trustedKeysFile;
    @ConfigProperty(name = "wayang.management.deployment.state-dir") String stateDir;
    @ConfigProperty(name = "wayang.management.connect-timeout", defaultValue = "5S") Duration connectTimeout;
    @ConfigProperty(name = "wayang.management.deployment.download-timeout", defaultValue = "120S") Duration downloadTimeout;

    @Inject ManagementCredentialStore credentials;
    @Inject jakarta.enterprise.inject.Instance<DeploymentInstaller> installers;

    @Override
    public Set<String> commandTypes() {
        return Set.of("APPLY_DEPLOYMENT");
    }

    @Override
    public CommandResult execute(Command command) throws Exception {
        if (!installers.isResolvable()) throw new IOException("No DeploymentInstaller bean is provided by this host");
        DeploymentInstaller installer = installers.get();
        String token = credentials.load().orElseThrow(() -> new IOException("Runtime is not registered"));
        var client = new ManagementArtifactClient(URI.create(endpoint), connectTimeout, downloadTimeout);
        Path state = Path.of(stateDir);
        var trust = PublisherKeyTrust.parse(Files.readString(Path.of(trustedKeysFile)));
        var executor = new ApplyDeploymentExecutor(trust, new DeploymentLedger(state.resolve("ledger")), installer,
                (uri, a, m, dest, max) -> client.download(token, uri, a, m, dest, max), state.resolve("work"));
        return executor.execute(command);
    }
}
