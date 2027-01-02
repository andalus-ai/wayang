package tech.kayys.wayang.integration.camel.storage;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Path;
import java.nio.file.FileSystem;
import java.nio.file.SecureDirectoryStream;

/**
 * Resolves an opaque IR policy identifier to an operator-owned storage root.
 *
 * Implementations must authenticate tenant/policy ownership and open the configured root
 * without following symbolic links. They must return a fresh, independently closeable
 * directory handle for each invocation. A path string from an integration definition is
 * never accepted by this API.
 */
@FunctionalInterface
public interface FileStoragePolicyResolver {
    ResolvedFileStoragePolicy resolve(String tenantId, String storagePolicyId) throws IOException;

    interface ResolvedFileStoragePolicy extends AutoCloseable {
        /**
         * Opens the already-authorized storage root as a secure directory handle.
         * Providers without SecureDirectoryStream support must fail closed.
         */
        SecureDirectoryStream<Path> openRoot() throws IOException;

        /** Returns the filesystem associated with the opened policy root. */
        FileSystem fileSystem();

        long maxFileBytes();
        int maxMessagesPerPoll();
        boolean readAllowed();
        boolean writeAllowed();

        @Override
        default void close() throws IOException {
            // Implementations may release policy-specific resources here.
        }

        static SecureDirectoryStream<Path> requireSecure(DirectoryStream<Path> stream) throws IOException {
            if (stream instanceof SecureDirectoryStream<?> secure) {
                @SuppressWarnings("unchecked")
                SecureDirectoryStream<Path> typed = (SecureDirectoryStream<Path>) secure;
                return typed;
            }
            stream.close();
            throw new IOException("Filesystem provider does not support SecureDirectoryStream");
        }
    }
}
