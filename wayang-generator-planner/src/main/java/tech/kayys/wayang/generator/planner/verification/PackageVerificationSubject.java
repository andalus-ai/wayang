package tech.kayys.wayang.generator.planner.verification;

/** Content facts supplied to the independent provenance verifier after digest validation. */
public record PackageVerificationSubject(PackageCoordinate coordinate, String actualDigest, long sizeBytes) {
    public PackageVerificationSubject {
        if (coordinate == null) throw new NullPointerException("coordinate");
        if (actualDigest == null || !actualDigest.matches("sha256:[a-f0-9]{64}")) {
            throw new IllegalArgumentException("actualDigest must be a canonical sha256 digest");
        }
        if (sizeBytes < 0) throw new IllegalArgumentException("sizeBytes must not be negative");
    }
}
