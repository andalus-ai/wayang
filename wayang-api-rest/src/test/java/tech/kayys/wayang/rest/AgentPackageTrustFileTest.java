package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tech.kayys.wayang.agent.AgentPackageTrustStore;

class AgentPackageTrustFileTest {
    @TempDir
    Path directory;

    @Test
    void parsesOperatorPublisherKeyAndEnforcesNamespaceAndValidity() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        String content = entry("acme:publisher", "release-2026", pair, "acme:,internal:",
                "2026-01-01T00:00:00Z", "2027-01-01T00:00:00Z", "false");

        AgentPackageTrustStore trust = AgentPackageTrustFile.parse("# operator-managed keys\n" + content);

        var key = trust.find("acme:publisher", "release-2026").orElseThrow();
        assertTrue(key.validAt(java.time.Instant.parse("2026-12-16T00:00:00Z")));
        assertTrue(key.permits("acme:billing-agent"));
        assertTrue(key.permits("internal:ops-agent"));
        assertFalse(key.permits("other:agent"));
        assertEquals(pair.getPublic(), key.publicKey());
    }

    @Test
    void revokedKeyIsLoadedButNeverTrusted() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        AgentPackageTrustStore trust = AgentPackageTrustFile.parse(entry("acme:publisher", "key-1", pair,
                "acme:", "2026-01-01T00:00:00Z", "2027-01-01T00:00:00Z", "true"));

        assertFalse(trust.find("acme:publisher", "key-1").orElseThrow()
                .validAt(java.time.Instant.parse("2026-12-16T00:00:00Z")));
    }

    @Test
    void rejectsMalformedDuplicateAndEmptyTrustEntries() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        String valid = entry("acme:publisher", "key-1", pair, "acme:",
                "2026-01-01T00:00:00Z", "2027-01-01T00:00:00Z", "false");
        assertThrows(IllegalArgumentException.class, () -> AgentPackageTrustFile.parse(""));
        assertThrows(IllegalArgumentException.class, () -> AgentPackageTrustFile.parse(valid + valid));
        assertThrows(IllegalArgumentException.class, () -> AgentPackageTrustFile.parse(
                entry("acme:publisher", "key-1", pair, "acme:", "2026-01-01T00:00:00Z",
                        "2027-01-01T00:00:00Z", "sometimes")));
        assertThrows(IllegalArgumentException.class, () -> AgentPackageTrustFile.parse(
                entry("acme:publisher", "key-1", pair, "invalid", "2026-01-01T00:00:00Z",
                        "2027-01-01T00:00:00Z", "false")));
    }

    @Test
    void loadsOnlyBoundedRegularFiles() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Path file = directory.resolve("publisher-trust.txt");
        Files.writeString(file, entry("acme:publisher", "key-1", pair, "acme:",
                "2026-01-01T00:00:00Z", "2027-01-01T00:00:00Z", "false"));
        assertTrue(AgentPackageTrustFile.load(file).find("acme:publisher", "key-1").isPresent());
        assertThrows(IllegalStateException.class, () -> AgentPackageTrustFile.load(directory.resolve("missing")));
        assertThrows(IllegalArgumentException.class, () -> AgentPackageTrustFile.load(directory));
    }

    @Test
    void rejectsOversizedAndInvalidUtf8TrustFiles() throws Exception {
        Path oversized = directory.resolve("oversized.txt");
        Files.write(oversized, new byte[AgentPackageTrustFile.MAX_FILE_BYTES + 1]);
        assertThrows(IllegalArgumentException.class, () -> AgentPackageTrustFile.load(oversized));

        Path invalidUtf8 = directory.resolve("invalid-utf8.txt");
        Files.write(invalidUtf8, new byte[] {(byte) 0xc3, (byte) 0x28});
        assertThrows(IllegalStateException.class, () -> AgentPackageTrustFile.load(invalidUtf8));
    }

    private static String entry(String publisher, String keyId, KeyPair pair, String prefixes,
            String notBefore, String notAfter, String revoked) {
        return publisher + "|" + keyId + "|"
                + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()) + "|"
                + prefixes + "|" + notBefore + "|" + notAfter + "|" + revoked + "\n";
    }
}
