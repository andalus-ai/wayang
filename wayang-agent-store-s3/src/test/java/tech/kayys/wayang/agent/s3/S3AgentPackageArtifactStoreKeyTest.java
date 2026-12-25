package tech.kayys.wayang.agent.s3;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import static org.junit.jupiter.api.Assertions.*;

class S3AgentPackageArtifactStoreKeyTest {
    @Test void objectKeysAreContentAddressedAndNamespaced() {
        try (S3Client client = S3Client.builder().region(Region.US_EAST_1).build()) {
            S3AgentPackageArtifactStore store = new S3AgentPackageArtifactStore(client, "wayang-artifacts", "/tenant-a/");
            String digest = "a".repeat(64);
            assertEquals("tenant-a/objects/sha256/aa/" + digest, store.objectKey(digest));
            assertThrows(IllegalArgumentException.class, () -> store.objectKey("../invalid"));
        }
    }
    @Test void coordinateKeysAreStableAndHideCallerInput() {
        try (S3Client client = S3Client.builder().region(Region.US_EAST_1).build()) {
            S3AgentPackageArtifactStore store = new S3AgentPackageArtifactStore(client, "wayang-artifacts", "tenant-a");
            String first = store.coordinateKey("com.example.agent", "1.2.3");
            assertEquals(first, store.coordinateKey("com.example.agent", "1.2.3"));
            assertFalse(first.contains("com.example.agent"));
            assertNotEquals(first, store.coordinateKey("com.example.agent", "1.2.4"));
        }
    }
}
