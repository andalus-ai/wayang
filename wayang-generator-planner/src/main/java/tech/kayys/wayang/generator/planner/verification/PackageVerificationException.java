package tech.kayys.wayang.generator.planner.verification;

/** Fail-closed package verification failure. */
public final class PackageVerificationException extends Exception {
    public PackageVerificationException(String message) {
        super(message);
    }

    public PackageVerificationException(String message, Throwable cause) {
        super(message, cause);
    }
}
