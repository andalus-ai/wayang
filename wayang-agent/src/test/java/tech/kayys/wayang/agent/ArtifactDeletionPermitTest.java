package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class ArtifactDeletionPermitTest {

    @Test
    void permitIsBoundToTheClaimDigestAndOpaqueToken() {
        String digest = "a".repeat(64);
        var claim = new AgentPackageArtifactCatalog.DigestClaim(
                digest, "opaque-claim-token", Instant.now().plusSeconds(30), 1);

        ArtifactDeletionPermit permit = ArtifactDeletionPermit.fromClaim(claim);

        assertEquals(digest, permit.sha256());
        assertEquals("opaque-claim-token", permit.claimToken());
    }

    @Test
    void ordinaryArtifactStoreDoesNotExposePrivilegedDeletion() {
        assertFalse(CollectableAgentPackageArtifactStore.class
                .isAssignableFrom(AgentPackageArtifactStore.class));
    }

    @Test
    void invalidClaimsCannotCreatePermits() {
        assertThrows(IllegalArgumentException.class, () -> ArtifactDeletionPermit.fromClaim(
                new AgentPackageArtifactCatalog.DigestClaim(
                        "invalid", "opaque-claim-token", Instant.now().plusSeconds(30), 1)));
        assertThrows(IllegalArgumentException.class, () -> ArtifactDeletionPermit.fromClaim(null));
    }
}
