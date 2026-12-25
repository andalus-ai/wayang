package tech.kayys.wayang.rest.management;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Operator-configured Console publisher keys. File format: one {@code keyId=<base64 Ed25519
 * SubjectPublicKeyInfo DER>} per line; {@code #} comments and blank lines are ignored.
 * Removing a line revokes the key. The signed payload matches the Console:
 * {@code artifactDigest "\n" manifestDigest "\n" keyId} (UTF-8).
 */
public final class PublisherKeyTrust {
    private final Map<String, PublicKey> keys;

    private PublisherKeyTrust(Map<String, PublicKey> keys) {
        this.keys = Map.copyOf(keys);
    }

    public static PublisherKeyTrust parse(String text) {
        Map<String, PublicKey> keys = new HashMap<>();
        for (String raw : text.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int eq = line.indexOf('=');
            if (eq < 1) throw new IllegalArgumentException("Trusted key line must be keyId=base64");
            String id = line.substring(0, eq).strip();
            try {
                PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(
                        new X509EncodedKeySpec(Base64.getDecoder().decode(line.substring(eq + 1).strip())));
                if (keys.put(id, key) != null) throw new IllegalArgumentException("Duplicate trusted key id");
            } catch (java.security.GeneralSecurityException | IllegalArgumentException e) {
                if (e instanceof IllegalArgumentException iae && iae.getMessage() != null
                        && iae.getMessage().startsWith("Duplicate")) throw iae;
                throw new IllegalArgumentException("Trusted key is not valid Ed25519 SPKI base64");
            }
        }
        return new PublisherKeyTrust(keys);
    }

    public boolean isEmpty() {
        return keys.isEmpty();
    }

    public boolean verify(String keyId, String artifactDigest, String manifestDigest, String signatureBase64) {
        PublicKey key = keyId == null ? null : keys.get(keyId);
        if (key == null || signatureBase64 == null) return false;
        try {
            Signature v = Signature.getInstance("Ed25519");
            v.initVerify(key);
            v.update((artifactDigest + "\n" + manifestDigest + "\n" + keyId).getBytes(StandardCharsets.UTF_8));
            return v.verify(Base64.getDecoder().decode(signatureBase64));
        } catch (java.security.GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }
}
