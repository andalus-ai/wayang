package tech.kayys.wayang.generator.planner.verification;

/** Result returned by an operator-trusted signature/attestation policy implementation. */
public record ProvenanceVerification(boolean verified, String publisherId, String provenanceRef,
                                      String subjectDigest, long subjectSizeBytes,
                                      String verifierId, String trustPolicyId) {
    public ProvenanceVerification {
        require(publisherId, "publisherId");
        require(provenanceRef, "provenanceRef");
        if (subjectDigest == null || !subjectDigest.matches("sha256:[a-f0-9]{64}")) {
            throw new IllegalArgumentException("subjectDigest must be a canonical sha256 digest");
        }
        if (subjectSizeBytes < 0) throw new IllegalArgumentException("subjectSizeBytes must not be negative");
        require(verifierId, "verifierId");
        require(trustPolicyId, "trustPolicyId");
    }

    private static void require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}
