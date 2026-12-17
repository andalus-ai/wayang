package tech.kayys.wayang.generator.planner.verification;

/** Result returned by an operator-trusted signature/attestation policy implementation. */
public record ProvenanceVerification(boolean verified, String publisherId, String provenanceRef,
                                      String verifierId, String trustPolicyId) {
    public ProvenanceVerification {
        require(publisherId, "publisherId");
        require(provenanceRef, "provenanceRef");
        require(verifierId, "verifierId");
        require(trustPolicyId, "trustPolicyId");
    }

    private static void require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}
