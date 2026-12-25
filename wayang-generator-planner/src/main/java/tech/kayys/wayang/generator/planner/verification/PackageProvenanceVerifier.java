package tech.kayys.wayang.generator.planner.verification;

/**
 * Independently validates publisher trust, signatures and attestation subject binding.
 * Implementations and their trust roots/policies must be supplied by the host operator.
 */
@FunctionalInterface
public interface PackageProvenanceVerifier {
    ProvenanceVerification verify(PackageVerificationSubject subject) throws PackageVerificationException;
}
