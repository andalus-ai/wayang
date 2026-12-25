package tech.kayys.wayang.rest.management;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.arc.lookup.LookupIfProperty;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import tech.kayys.wayang.rest.WorkspaceConfig;

/** Wires the workspace installer when {@code wayang.management.deployment.installer=workspace}. */
@ApplicationScoped
public class WorkspaceDeploymentInstallerProducer {
    @ConfigProperty(name = "wayang.management.deployment.tenant", defaultValue = "default") String tenant;
    @ConfigProperty(name = "wayang.management.deployment.project") java.util.Optional<String> project;
    @ConfigProperty(name = "wayang.management.deployment.runtime-version", defaultValue = "0.0.0") String version;
    @ConfigProperty(name = "wayang.management.deployment.capabilities", defaultValue = "") String capabilities;
    @ConfigProperty(name = "wayang.management.deployment.triggers", defaultValue = "false") boolean triggers;
    @Inject WorkspaceConfig workspace;

    @Produces
    @ApplicationScoped
    @LookupIfProperty(name = "wayang.management.deployment.installer", stringValue = "workspace")
    DeploymentInstaller workspaceInstaller() {
        String target = project.filter(s -> !s.isBlank()).orElseThrow(() ->
                new IllegalStateException("wayang.management.deployment.project is required for the workspace installer"));
        Set<String> caps = Arrays.stream(capabilities.split(",")).map(String::strip).filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        return new WorkspaceDeploymentInstaller(WorkspaceDeploymentInstaller.port(workspace.service()), tenant,
                target, version, caps, triggers);
    }
}
