package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class PodmanInspectParserTest {
    private static final String VALID = """
            [{
              "Id":"abcdef0123456789abcdef0123456789",
              "Image":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "ImageName":"registry.example/worker@sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "State":{"Running":true,"Status":"running","Pid":1234,"ExitCode":0,"CgroupPath":"/user.slice/libpod-abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789.scope"},
              "HostConfig":{
                "NetworkMode":"none","ReadonlyRootfs":true,"Privileged":false,
                "PidMode":"private","IpcMode":"private","UTSMode":"private","UsernsMode":"private",
                "CapDrop":["ALL"],"SecurityOpt":["no-new-privileges","seccomp=/etc/worker.json"],
                "Memory":536870912,"PidsLimit":64
              },
              "Mounts":[{"Type":"bind","Source":"/var/lib/wayang/pkg","Destination":"/opt/wayang/worker/packages/0","Mode":"ro","RW":false,"Propagation":"rprivate"}],
              "PodmanVersionMetadata":{"Version":"future-version"}
            }]
            """;

    private final PodmanInspectParser parser = new PodmanInspectParser();

    @Test
    void parsesSupportedContainerStateHostConfigurationAndMounts() {
        var document = parser.parse(VALID.getBytes(StandardCharsets.UTF_8));
        assertEquals("abcdef0123456789abcdef0123456789", document.id());
        assertEquals("sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", document.imageId());
        assertEquals(Boolean.TRUE, document.state().running());
        assertEquals("/user.slice/libpod-abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789.scope", document.state().cgroupPath());
        assertEquals("none", document.hostConfiguration().networkMode());
        assertEquals(Boolean.TRUE, document.hostConfiguration().readOnlyRootFilesystem());
        assertEquals(java.util.List.of("ALL"), document.hostConfiguration().capabilityDrops());
        assertEquals(Boolean.FALSE, document.mounts().getFirst().readWrite());
    }

    @Test
    void rejectsDuplicateFieldsAtEveryDepth() {
        String duplicate = VALID.replace("\"Running\":true", "\"Running\":false,\"Running\":true");
        assertThrows(IllegalArgumentException.class, () -> parser.parse(duplicate.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rejectsMultipleContainersAndTrailingJson() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse(
                ("[" + VALID.substring(1, VALID.length() - 1) + "," + VALID.substring(1, VALID.length() - 1) + "]")
                        .getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> parser.parse((VALID + "{}").getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rejectsMissingRequiredSectionsAndWrongSecurityFieldTypes() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse(
                "[{\"Id\":\"abcdef0123456789\",\"State\":{},\"HostConfig\":{}}]"
                        .getBytes(StandardCharsets.UTF_8)));
        String wrongType = VALID.replace("\"ReadonlyRootfs\":true", "\"ReadonlyRootfs\":\"true\"");
        assertThrows(IllegalArgumentException.class, () -> parser.parse(wrongType.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rejectsMalformedAndOversizedDocuments() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse("{".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(new byte[4 * 1024 * 1024 + 1]));
    }

    @Test
    void rejectsInvalidContainerIdentityAndMalformedMountEntry() {
        String invalidId = VALID.replace("abcdef0123456789abcdef0123456789", "not-an-id");
        assertThrows(IllegalArgumentException.class, () -> parser.parse(invalidId.getBytes(StandardCharsets.UTF_8)));
        String invalidMount = VALID.replace("\"RW\":false", "\"RW\":\"false\"");
        assertThrows(IllegalArgumentException.class, () -> parser.parse(invalidMount.getBytes(StandardCharsets.UTF_8)));
    }
}
