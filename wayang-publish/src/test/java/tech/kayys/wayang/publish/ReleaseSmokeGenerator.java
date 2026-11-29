package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Not a unit test: CI runs it with {@code -Dwayang.release.smoke.dir=DIR} to write real generated projects (STANDALONE and
 * SERVICE) that the workflow then builds with {@code mvn package} and starts with {@code java -jar target/app.jar info}.
 * Skipped in a normal build.
 */
@EnabledIfSystemProperty(named = "wayang.release.smoke.dir", matches = ".+")
class ReleaseSmokeGenerator {

    @Test
    void writesStandaloneAndServiceProjects() throws Exception {
        Path root = Path.of(System.getProperty("wayang.release.smoke.dir"));
        String version = System.getProperty("wayang.release.smoke.version", "0.0.1");
        for (ReleaseOptions.Target target : new ReleaseOptions.Target[] {ReleaseOptions.Target.STANDALONE, ReleaseOptions.Target.SERVICE}) {
            var o = new ReleaseOptions(target, "com.acme", "smoke-" + target.name().toLowerCase(), "1.0.0", "com.acme.smoke", version, 8080);
            var project = Publisher.generate(PublishTest.bundle(true, false, "Smoke"), o);
            Path dir = root.resolve(target.name().toLowerCase());
            for (Map.Entry<String, byte[]> f : project.files().entrySet()) {
                Path file = dir.resolve(f.getKey()).normalize();
                assertTrue(file.startsWith(dir), "generated path escapes the project: " + f.getKey());
                Files.createDirectories(file.getParent());
                Files.write(file, f.getValue());
            }
            assertTrue(Files.isRegularFile(dir.resolve("pom.xml")));
        }
    }
}
