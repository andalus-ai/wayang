package tech.kayys.wayang.generator.planner.verification;

import tech.kayys.wayang.generator.planner.lock.DependencyNode;
import tech.kayys.wayang.generator.planner.lock.LockedProvider;
import tech.kayys.wayang.generator.planner.lock.LockedTemplatePack;
import tech.kayys.wayang.generator.planner.lock.SourceGenerationLock;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Verifies exact package coordinates, streamed content digests and independent provenance.
 * It does not load, execute, cache or authorize provider code for later execution.
 */
public final class PackageVerificationService {
    private static final int BUFFER_SIZE = 16 * 1024;

    private final PackageArtifactResolver resolver;
    private final PackageProvenanceVerifier provenanceVerifier;
    private final long maximumPackageBytes;

    public PackageVerificationService(PackageArtifactResolver resolver,
                                      PackageProvenanceVerifier provenanceVerifier,
                                      long maximumPackageBytes) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.provenanceVerifier = Objects.requireNonNull(provenanceVerifier, "provenanceVerifier");
        if (maximumPackageBytes <= 0) throw new IllegalArgumentException("maximumPackageBytes must be positive");
        this.maximumPackageBytes = maximumPackageBytes;
    }

    /** Returns packages in the exact dependency order already validated by the lock model. */
    public static List<PackageCoordinate> coordinates(SourceGenerationLock lock) {
        Objects.requireNonNull(lock, "lock");
        Map<String, LockedProvider> providers = new HashMap<>();
        lock.providers().forEach(p -> providers.put(p.id(), p));
        Map<String, LockedTemplatePack> packs = new HashMap<>();
        lock.templatePacks().forEach(p -> packs.put(p.id(), p));
        List<PackageCoordinate> coordinates = new ArrayList<>();
        for (DependencyNode node : lock.dependencyOrder()) {
            if (node.kind() == DependencyNode.Kind.PROVIDER) {
                LockedProvider p = providers.get(node.id());
                coordinates.add(new PackageCoordinate(PackageKind.PROVIDER, p.id(), p.version(),
                        p.packageDigest(), p.publisherId(), p.provenanceRef(), p.repositoryId()));
            } else {
                LockedTemplatePack p = packs.get(node.id());
                coordinates.add(new PackageCoordinate(PackageKind.TEMPLATE_PACK, p.id(), p.version(),
                        p.packageDigest(), p.publisherId(), p.provenanceRef(), p.repositoryId()));
            }
        }
        return List.copyOf(coordinates);
    }

    public VerificationReceipt verify(PackageCoordinate expected)
            throws IOException, PackageVerificationException {
        Objects.requireNonNull(expected, "expected");
        ResolvedPackageArtifact artifact = resolver.resolve(expected);
        if (artifact == null) throw new PackageVerificationException("Package resolver returned no artifact");
        try (artifact) {
            if (!expected.equals(artifact.coordinate())) {
                throw new PackageVerificationException("Resolved package coordinate does not match the lock");
            }
            if (!expected.repositoryId().equals(artifact.repositoryId())) {
                throw new PackageVerificationException("Resolved package repository does not match the lock");
            }
            InputStream content = artifact.content();
            if (content == null) throw new PackageVerificationException("Resolved package has no content stream");
            MessageDigest digest;
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException("SHA-256 is unavailable", impossible);
            }
            byte[] buffer = new byte[BUFFER_SIZE];
            long size = 0;
            int read;
            while ((read = content.read(buffer)) != -1) {
                if (read == 0) continue;
                if (read > maximumPackageBytes - size) {
                    throw new PackageVerificationException("Package exceeds configured byte limit");
                }
                size += read;
                digest.update(buffer, 0, read);
            }
            String actualDigest = "sha256:" + HexFormat.of().formatHex(digest.digest());
            if (!expected.packageDigest().equals(actualDigest)) {
                throw new PackageVerificationException("Package content digest does not match the source-generation lock");
            }
            ProvenanceVerification result = provenanceVerifier.verify(
                    new PackageVerificationSubject(expected, actualDigest, size));
            if (result == null || !result.verified()) {
                throw new PackageVerificationException("Package provenance was not verified");
            }
            if (!actualDigest.equals(result.subjectDigest()) || size != result.subjectSizeBytes()) {
                throw new PackageVerificationException("Verified provenance subject does not match the package bytes");
            }
            if (!expected.publisherId().equals(result.publisherId())) {
                throw new PackageVerificationException("Verified publisher does not match the source-generation lock");
            }
            if (!expected.provenanceRef().equals(result.provenanceRef())) {
                throw new PackageVerificationException("Verified attestation does not match the source-generation lock");
            }
            return new VerificationReceipt(expected, actualDigest, size,
                    result.verifierId(), result.trustPolicyId());
        }
    }
}
