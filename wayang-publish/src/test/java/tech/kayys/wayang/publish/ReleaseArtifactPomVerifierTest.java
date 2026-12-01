package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ReleaseArtifactPomVerifierTest {

    @Test
    void acceptsPomWhoseWayangRootsMatchTheVerifiedLock() {
        var lock = ReleaseArtifactResolver.verify(ReleaseArtifactLockfile.create(
                List.of("wayang.bpmn.control-flow", "wayang.service.connector"), "1.2.3", false).json());
        String pom = pom(lock.pomRoots());

        assertDoesNotThrow(() -> ReleaseArtifactPomVerifier.verify(pom, lock));
    }

    @Test
    void acceptsGamelanWorkerAndItsSelectedExtensionRoots() {
        var lock = ReleaseArtifactResolver.verify(ReleaseArtifactLockfile.create(
                List.of("wayang.endpoints.kafka-publish"), "1.2.3", true).json());

        assertDoesNotThrow(() -> ReleaseArtifactPomVerifier.verify(pom(lock.pomRoots()), lock));
    }

    @Test
    void includesDirectPOMRootsInTheLockedArtifactClosure() {
        var lock = ReleaseArtifactResolver.verify(ReleaseArtifactLockfile.create(
                List.of("wayang.endpoints.kafka-publish"), "1.2.3", true,
                List.of("wayang-gamelan-worker", "wayang-connectors", "wayang-endpoints-kafka")).json());

        assertTrue(lock.pomRoots().contains("wayang-connectors"));
        assertTrue(lock.roots().contains("wayang-endpoints-kafka"));
        assertTrue(!lock.roots().contains("wayang-connectors"), "connector is a direct POM root, not a component-selected root");
        assertTrue(lock.artifacts().stream().anyMatch(a ->
                a.coordinate().artifactId().equals("wayang-connectors")));
        assertDoesNotThrow(() -> ReleaseArtifactPomVerifier.verify(pom(lock.pomRoots()), lock));
    }

    @Test
    void rejectsMissingAndExtraWayangRoots() {
        var lock = ReleaseArtifactResolver.verify(ReleaseArtifactLockfile.create(
                List.of("wayang.bpmn.control-flow", "wayang.service.connector"), "1.2.3", false).json());
        String mismatched = pom(List.of("wayang-embed", "wayang-not-selected"));

        var error = assertThrows(IllegalArgumentException.class,
                () -> ReleaseArtifactPomVerifier.verify(mismatched, lock));
        assertTrue(error.getMessage().contains("missing locked Wayang root"));
        assertTrue(error.getMessage().contains("unselected Wayang root"));
    }

    @Test
    void rejectsWrongWayangVersionPropertyAndDuplicateDeclarations() {
        var lock = ReleaseArtifactResolver.verify(ReleaseArtifactLockfile.create(
                List.of("wayang.bpmn.control-flow"), "1.2.3", false).json());
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <dependencies>
                    <dependency><groupId>tech.kayys.wayang</groupId><artifactId>wayang-embed</artifactId><version>1.2.3</version></dependency>
                    <dependency><groupId>tech.kayys.wayang</groupId><artifactId>wayang-embed</artifactId><version>${wayang.version}</version></dependency>
                  </dependencies>
                </project>
                """;

        var error = assertThrows(IllegalArgumentException.class,
                () -> ReleaseArtifactPomVerifier.verify(pom, lock));
        assertTrue(error.getMessage().contains("must use ${wayang.version}"));
        assertTrue(error.getMessage().contains("Duplicate direct Wayang dependency"));
    }

    @Test
    void rejectsDoctypeAndExternalEntityDeclarations() {
        var lock = ReleaseArtifactResolver.verify(ReleaseArtifactLockfile.create(
                List.of("wayang.bpmn.control-flow"), "1.2.3", false).json());
        String pom = """
                <!DOCTYPE project [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                <project><dependencies>&xxe;</dependencies></project>
                """;

        assertThrows(IllegalArgumentException.class,
                () -> ReleaseArtifactPomVerifier.verify(pom, lock));
    }

    private static String pom(List<String> roots) {
        String dependencies = roots.stream().map(id -> """
                <dependency>
                  <groupId>tech.kayys.wayang</groupId>
                  <artifactId>%s</artifactId>
                  <version>${wayang.version}</version>
                </dependency>
                """.formatted(id)).reduce("", String::concat);
        return """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <dependencies>%s</dependencies>
                  <build><plugins><plugin><dependencies>
                    <dependency><groupId>not.wayang</groupId><artifactId>ignored</artifactId><version>1</version></dependency>
                  </dependencies></plugin></plugins></build>
                </project>
                """.formatted(dependencies);
    }
}
