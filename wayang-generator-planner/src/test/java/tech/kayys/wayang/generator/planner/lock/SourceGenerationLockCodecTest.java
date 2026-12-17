package tech.kayys.wayang.generator.planner.lock;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SourceGenerationLockCodecTest {
    private static final String DIGEST_A = "sha256:" + "a".repeat(64);
    private static final String DIGEST_B = "sha256:" + "b".repeat(64);
    private static final String DIGEST_C = "sha256:" + "c".repeat(64);

    private final SourceGenerationLockCodec codec = new SourceGenerationLockCodec();

    @Test
    void writesAndReadsDeterministically() {
        SourceGenerationLock lock = sample();
        String yaml = codec.write(lock);

        assertEquals(yaml, codec.write(codec.read(yaml)));
        assertEquals(lock, codec.read(yaml));
        assertTrue(yaml.startsWith("lockVersion: 1"));
        assertFalse(yaml.contains("&id"));
        assertFalse(yaml.contains("*id"));
        assertTrue(yaml.contains("id: wayang.other"));
    }

    @Test
    void rejectsUnknownFieldsAndDuplicateKeys() {
        String valid = codec.write(sample());
        assertThrows(IllegalArgumentException.class,
                () -> codec.read(valid.replace("projectId: orders", "projectId: orders\nunknownField: true")));
        assertThrows(IllegalArgumentException.class,
                () -> codec.read("lockVersion: 1\nlockVersion: 1\n"));
    }

    @Test
    void rejectsAliasesCustomTagsAndOversizedDocuments() {
        assertThrows(IllegalArgumentException.class, () -> codec.read("a: &anchor [one]\nb: *anchor\n"));
        assertThrows(IllegalArgumentException.class, () -> codec.read("!!java/object:java.lang.Runtime {}"));
        assertThrows(IllegalArgumentException.class,
                () -> codec.read("x".repeat(SourceGenerationLockCodec.MAX_DOCUMENT_CHARACTERS + 1)));
    }

    @Test
    void rejectsNonIntegerVersionAndExplicitNullOptionalFields() {
        assertThrows(IllegalArgumentException.class, () -> codec.read("lockVersion: 1.0\n"));
        String yaml = codec.write(sample()).replace("repositoryId: repo.community",
                "repositoryId: repo.community\n    configurationDigest: null");
        assertThrows(IllegalArgumentException.class, () -> codec.read(yaml));
    }

    @Test
    void rejectsDigestTamperingAndUnsupportedLockVersion() {
        String yaml = codec.write(sample());
        assertThrows(IllegalArgumentException.class,
                () -> codec.read(yaml.replace(DIGEST_A, DIGEST_B)));
        assertThrows(IllegalArgumentException.class,
                () -> codec.read(yaml.replace("lockVersion: 1", "lockVersion: 2")));
    }

    private static SourceGenerationLock sample() {
        LockedProvider provider = new LockedProvider("wayang.quarkus", "1.2.0", ">=1.0.0 <2.0.0",
                DIGEST_B, "kayys", "attestation:quarkus-1.2.0", "repo.community", null,
                List.of(), List.of("wayang.templates.java"));
        LockedTemplatePack pack = new LockedTemplatePack("wayang.templates.java", "2.1.0", DIGEST_C,
                "kayys", "attestation:templates-2.1.0", "repo.community", List.of());
        LockedProvider secondProvider = new LockedProvider("wayang.other", "1.0.0", ">=1.0.0 <2.0.0",
                "sha256:" + "e".repeat(64), "kayys", "attestation:other-1.0.0", "repo.community", null,
                List.of(), List.of());
        return SourceGenerationLock.seal("orders", "wayang.io/v1alpha1", DIGEST_A,
                List.of("standalone"), List.of(secondProvider, provider), List.of(pack),
                List.of(new DependencyNode(DependencyNode.Kind.TEMPLATE_PACK, "wayang.templates.java"),
                        new DependencyNode(DependencyNode.Kind.PROVIDER, "wayang.quarkus"),
                        new DependencyNode(DependencyNode.Kind.PROVIDER, "wayang.other")));
    }
}
