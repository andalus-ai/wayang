package tech.kayys.wayang.generator.host.package_store;

import java.io.IOException;

/** Fail-closed failure while persisting or opening verified package bytes. */
public final class PackageStoreException extends IOException {
    public PackageStoreException(String message) {
        super(message);
    }

    public PackageStoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
