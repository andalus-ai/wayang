package tech.kayys.wayang.agent.s3;

import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import tech.kayys.wayang.agent.AgentPackageArtifactStore;
import tech.kayys.wayang.agent.AgentPackageArtifactVerifier;
import tech.kayys.wayang.agent.AgentPackageReader;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/** Optional S3-compatible content-addressed archive store. */
public final class S3AgentPackageArtifactStore implements AgentPackageArtifactStore {
    public static final int MAX_ARCHIVE_BYTES = 64 * 1024 * 1024;
    private final S3Client client;
    private final String bucket;
    private final String prefix;

    public S3AgentPackageArtifactStore(S3Client client, String bucket, String prefix) {
        if (client == null) throw new IllegalArgumentException("S3 client is required");
        if (bucket == null || bucket.isBlank()) throw new IllegalArgumentException("S3 bucket is required");
        this.client = client;
        this.bucket = bucket;
        String normalized = prefix == null ? "" : prefix.trim();
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        this.prefix = normalized.isEmpty() ? "" : normalized + "/";
    }

    @Override
    public ArtifactReference put(AgentPackageArtifactVerifier.VerifiedArtifact verified, byte[] archive) {
        if (verified == null) throw new IllegalArgumentException("Verified artifact is required");
        if (archive == null || archive.length == 0 || archive.length > MAX_ARCHIVE_BYTES) {
            throw new IllegalArgumentException("Agent Package archive is empty or exceeds 64 MiB");
        }
        byte[] snapshot = archive.clone();
        String digest = sha256(snapshot);
        if (!MessageDigest.isEqual(digest.getBytes(StandardCharsets.US_ASCII),
                verified.archiveSha256().getBytes(StandardCharsets.US_ASCII))) {
            throw new IllegalArgumentException("Archive bytes do not match the verified artifact digest");
        }
        AgentPackageReader.Metadata metadata = verified.agentPackage().metadata();
        ArtifactReference reference = new ArtifactReference(metadata.id(), metadata.version(), digest);

        Optional<ArtifactReference> existing = find(metadata.id(), metadata.version());
        if (existing.isPresent()) {
            if (!existing.get().sha256().equals(digest)) {
                throw new IllegalStateException("Agent Package coordinate is immutable and already points to another digest");
            }
            verifyObject(digest);
            return reference;
        }

        if (get(digest).isEmpty()) {
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(objectKey(digest))
                    .contentType("application/zip").metadata(java.util.Map.of("sha256", digest)).build(),
                    RequestBody.fromBytes(snapshot));
        }

        try {
            client.putObject(PutObjectRequest.builder().bucket(bucket)
                    .key(coordinateKey(metadata.id(), metadata.version()))
                    .contentType("text/plain").ifNoneMatch("*").build(),
                    RequestBody.fromBytes((digest + "\n").getBytes(StandardCharsets.US_ASCII)));
        } catch (S3Exception conflict) {
            if (conflict.statusCode() != 409 && conflict.statusCode() != 412) throw conflict;
            Optional<ArtifactReference> raced = find(metadata.id(), metadata.version());
            if (raced.isEmpty() || !raced.get().sha256().equals(digest)) {
                throw new IllegalStateException("Agent Package coordinate was concurrently published with a different digest", conflict);
            }
        }
        return reference;
    }

    @Override
    public Optional<StoredArtifact> get(String digest) {
        if (!validDigest(digest)) return Optional.empty();
        try {
            String key = objectKey(digest);
            Optional<Long> storedLength = contentLength(key);
            if (storedLength.isEmpty()) return Optional.empty();
            if (storedLength.get() <= 0 || storedLength.get() > MAX_ARCHIVE_BYTES) {
                throw new IllegalStateException("Stored Agent Package artifact exceeds the configured size limit");
            }
            ResponseBytes<GetObjectResponse> response = client.getObjectAsBytes(
                    GetObjectRequest.builder().bucket(bucket).key(key).build());
            byte[] bytes = response.asByteArray();
            if (bytes.length != storedLength.get() || bytes.length == 0 || bytes.length > MAX_ARCHIVE_BYTES || !sha256(bytes).equals(digest)) {
                throw new IllegalStateException("Stored Agent Package artifact failed size or SHA-256 integrity validation");
            }
            return Optional.of(new StoredArtifact(digest, bytes));
        } catch (S3Exception e) {
            if (e.statusCode() == 404 || "NoSuchKey".equals(e.awsErrorDetails() == null ? null : e.awsErrorDetails().errorCode())) {
                return Optional.empty();
            }
            throw e;
        }
    }

    @Override
    public Optional<ArtifactReference> find(String packageId, String version) {
        if (packageId == null || packageId.isBlank() || version == null || version.isBlank()) return Optional.empty();
        try {
            String key = coordinateKey(packageId, version);
            Optional<Long> storedLength = contentLength(key);
            if (storedLength.isEmpty()) return Optional.empty();
            if (storedLength.get() <= 0 || storedLength.get() > 128) {
                throw new IllegalStateException("S3 Agent Package coordinate index has an invalid size");
            }
            ResponseBytes<GetObjectResponse> response = client.getObjectAsBytes(
                    GetObjectRequest.builder().bucket(bucket).key(key).build());
            if (response.asByteArray().length != storedLength.get()) {
                throw new IllegalStateException("S3 Agent Package coordinate changed while being read");
            }
            String digest = response.asUtf8String().strip();
            if (!validDigest(digest)) throw new IllegalStateException("S3 Agent Package coordinate index is corrupt");
            return Optional.of(new ArtifactReference(packageId, version, digest));
        } catch (S3Exception e) {
            if (e.statusCode() == 404 || "NoSuchKey".equals(e.awsErrorDetails() == null ? null : e.awsErrorDetails().errorCode())) {
                return Optional.empty();
            }
            throw e;
        }
    }

    private Optional<Long> contentLength(String key) {
        try {
            return Optional.ofNullable(client.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build()).contentLength());
        } catch (S3Exception e) {
            if (e.statusCode() == 404 || "NoSuchKey".equals(e.awsErrorDetails() == null ? null : e.awsErrorDetails().errorCode())) {
                return Optional.empty();
            }
            throw e;
        }
    }

    private void verifyObject(String digest) {
        if (get(digest).isEmpty()) throw new IllegalStateException("Agent Package coordinate points to a missing archive");
    }

    String objectKey(String digest) {
        if (!validDigest(digest)) throw new IllegalArgumentException("Invalid SHA-256 digest");
        return prefix + "objects/sha256/" + digest.substring(0, 2) + "/" + digest;
    }

    String coordinateKey(String packageId, String version) {
        if (packageId == null || packageId.isBlank() || version == null || version.isBlank()) {
            throw new IllegalArgumentException("Package ID and version are required");
        }
        return prefix + "coordinates/" + sha256((packageId + "\n" + version).getBytes(StandardCharsets.UTF_8)) + ".ref";
    }

    private static boolean validDigest(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
