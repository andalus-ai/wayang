package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PodmanInspectClientTest {
    @TempDir Path temp;

    private PodmanInspectClient.Configuration configuration() throws Exception {
        Path executable = Files.writeString(temp.resolve("podman"), "not executed by these contract tests");
        executable.toFile().setExecutable(true);
        return new PodmanInspectClient.Configuration(executable,
                Map.of("HOME", temp.toString(), "XDG_RUNTIME_DIR", temp.toString()),
                Duration.ofSeconds(5), 1024 * 1024, 16 * 1024);
    }

    @Test
    void buildsFixedArgumentVectorWithoutShellOrCallerSuppliedFlags() throws Exception {
        var config = configuration();
        assertEquals(java.util.List.of(config.executable().toString(),
                "--log-level=error", "inspect", "--format=json", "abcdef0123456789"),
                PodmanInspectClient.command(config, "abcdef0123456789"));
    }

    @Test
    void rejectsNonHexOrShortContainerIdentifiers() throws Exception {
        var client = new PodmanInspectClient();
        var config = configuration();
        assertThrows(IllegalArgumentException.class, () -> client.inspect(config, "latest"));
        assertThrows(IllegalArgumentException.class, () -> client.inspect(config, "abcdef"));
        assertThrows(IllegalArgumentException.class, () -> client.inspect(config, "abcdef0123456789;rm"));
    }

    @Test
    void rejectsEnvironmentKeysOutsideTheRootlessRuntimeAllowlist() throws Exception {
        Path executable = Files.writeString(temp.resolve("podman-env"), "not executed");
        executable.toFile().setExecutable(true);
        assertThrows(IllegalArgumentException.class, () -> new PodmanInspectClient.Configuration(
                executable, Map.of("PATH", "/usr/bin", "AWS_ACCESS_KEY_ID", "secret"),
                Duration.ofSeconds(5), 1024, 1024));
    }

    @Test
    void rejectsUnboundedTimeoutAndOutputConfiguration() throws Exception {
        Path executable = Files.writeString(temp.resolve("podman-limits"), "not executed");
        executable.toFile().setExecutable(true);
        assertThrows(IllegalArgumentException.class, () -> new PodmanInspectClient.Configuration(
                executable, Map.of(), Duration.ofMinutes(2), 1024, 1024));
        assertThrows(IllegalArgumentException.class, () -> new PodmanInspectClient.Configuration(
                executable, Map.of(), Duration.ofSeconds(1), 8 * 1024 * 1024, 1024));
    }
}
