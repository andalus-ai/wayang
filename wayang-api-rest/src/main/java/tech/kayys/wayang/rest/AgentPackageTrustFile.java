package tech.kayys.wayang.rest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Base64;

import tech.kayys.wayang.agent.AgentPackageTrustStore;

/**
 * Loads publisher trust from an operator-owned file.
 *
 * <p>Each non-comment line has seven pipe-delimited fields:
 * {@code publisherId|keyId|base64X509Ed25519PublicKey|prefix1,prefix2|notBefore|notAfter|revoked}.
 * Times are ISO-8601 instants. Removing a key revokes it; setting the last field to true
 * revokes it immediately. Package archives never contribute trust configuration.</p>
 */
public final class AgentPackageTrustFile {
    public static final int MAX_FILE_BYTES = 1024 * 1024;

    private AgentPackageTrustFile() {}

    public static AgentPackageTrustStore load(Path path) {
        if (path == null) throw new IllegalArgumentException("Agent Package trust file path is required");
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Agent Package trust file must be an existing regular file");
        }
        try {
            byte[] bytes = readBounded(path);
            String content = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            return parse(content);
        } catch (CharacterCodingException e) {
            throw new IllegalStateException("Agent Package trust file must be valid UTF-8", e);
        } catch (IOException e) {
            throw new IllegalStateException("Agent Package trust file could not be read", e);
        }
    }

    public static AgentPackageTrustStore parse(String content) {
        if (content == null) throw new IllegalArgumentException("Agent Package trust content is required");
        AgentPackageTrustStore.InMemory trust = new AgentPackageTrustStore.InMemory();
        Set<String> coordinates = new HashSet<>();
        int count = 0;
        int lineNumber = 0;
        for (String raw : content.split("\\R", -1)) {
            lineNumber++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] fields = line.split("\\|", -1);
            if (fields.length != 7) throw invalid(lineNumber, "expected exactly seven pipe-delimited fields");
            for (int i = 0; i < fields.length; i++) fields[i] = fields[i].strip();
            try {
                String publisher = required(fields[0], "publisherId");
                String keyId = required(fields[1], "keyId");
                String coordinate = publisher.length() + ":" + publisher + keyId;
                if (!coordinates.add(coordinate)) throw new IllegalArgumentException("duplicate publisher/key coordinate");
                PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(
                        new X509EncodedKeySpec(Base64.getDecoder().decode(fields[2])));
                List<String> prefixes = new ArrayList<>();
                for (String prefix : fields[3].split(",", -1)) prefixes.add(prefix.strip());
                Instant notBefore = Instant.parse(required(fields[4], "notBefore"));
                Instant notAfter = Instant.parse(required(fields[5], "notAfter"));
                String revokedValue = required(fields[6], "revoked");
                if (!"true".equalsIgnoreCase(revokedValue) && !"false".equalsIgnoreCase(revokedValue)) {
                    throw new IllegalArgumentException("revoked must be true or false");
                }
                trust.trust(new AgentPackageTrustStore.TrustedPublisherKey(publisher, keyId, key,
                        prefixes, notBefore, notAfter, Boolean.parseBoolean(revokedValue)));
                count++;
            } catch (java.security.GeneralSecurityException | java.time.DateTimeException | IllegalArgumentException e) {
                throw invalid(lineNumber, e.getMessage() == null ? "invalid trust entry" : e.getMessage(), e);
            }
        }
        if (count == 0) throw new IllegalArgumentException("Agent Package trust file contains no trusted publisher keys");
        return trust;
    }

    private static byte[] readBounded(Path path) throws IOException {
        Set<java.nio.file.OpenOption> options = new HashSet<>();
        options.add(StandardOpenOption.READ);
        options.add(LinkOption.NOFOLLOW_LINKS);
        try (SeekableByteChannel channel = Files.newByteChannel(path, options);
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            ByteBuffer buffer = ByteBuffer.allocate(8192);
            int total = 0;
            int read;
            while ((read = channel.read(buffer)) >= 0) {
                if (read == 0) continue;
                total += read;
                if (total > MAX_FILE_BYTES) throw new IllegalArgumentException("Agent Package trust file exceeds 1 MiB");
                output.write(buffer.array(), 0, read);
                buffer.clear();
            }
            return output.toByteArray();
        }
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required");
        return value;
    }

    private static IllegalArgumentException invalid(int line, String message) {
        return new IllegalArgumentException("Invalid Agent Package trust entry at line " + line + ": " + message);
    }

    private static IllegalArgumentException invalid(int line, String message, Throwable cause) {
        return new IllegalArgumentException("Invalid Agent Package trust entry at line " + line + ": " + message, cause);
    }
}
