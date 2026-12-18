package tech.kayys.wayang.generator.planner.verification;

/** Immutable evidence of one successful byte and provenance verification pass. */
public record VerificationReceipt(PackageCoordinate coordinate, String verifiedDigest, long sizeBytes,
                                  String verifierId, String trustPolicyId) {
    public VerificationReceipt {
        if (coordinate == null) throw new NullPointerException("coordinate");
        if (!coordinate.packageDigest().equals(verifiedDigest)) {
            throw new IllegalArgumentException("verifiedDigest must match the locked package digest");
        }
        if (sizeBytes < 0) throw new IllegalArgumentException("sizeBytes must not be negative");
        if (verifierId == null || verifierId.isBlank()) throw new IllegalArgumentException("verifierId must not be blank");
        if (trustPolicyId == null || trustPolicyId.isBlank()) throw new IllegalArgumentException("trustPolicyId must not be blank");
    }
}
