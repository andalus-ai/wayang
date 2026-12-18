package tech.kayys.wayang.rest.management;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.management.client.ManagementCredentialFile;

/**
 * Optional single-node credential store. Configure a path on a persistent, access-controlled
 * volume; clustered deployments should replace this bean with a shared secret-store adapter.
 */
@ApplicationScoped
public class FileManagementCredentialStore implements ManagementCredentialStore {
    @ConfigProperty(name = "wayang.management.credential-file")
    Optional<String> configuredPath;

    private ManagementCredentialFile file() throws IOException {
        String value = configuredPath.orElseThrow(() ->
                new IOException("wayang.management.credential-file must be configured before management credentials can be stored"));
        return new ManagementCredentialFile(Path.of(value));
    }

    @Override
    public synchronized Optional<String> load() throws IOException {
        return file().load();
    }

    @Override
    public synchronized void save(String registrationToken) throws IOException {
        file().save(registrationToken);
    }

    @Override
    public synchronized void clear() throws IOException {
        file().clear();
    }
}
