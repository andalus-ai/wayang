package tech.kayys.wayang.integration.camel.storage;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable operator-configured storage policy registry.
 *
 * The configured root is never resolved with toRealPath() and is never opened as one
 * unchecked path. It is traversed from the filesystem root through SecureDirectoryStream
 * handles, rejecting symbolic links at every component.
 */
public final class FileSystemFileStoragePolicyResolver implements FileStoragePolicyResolver {
    private final Map<PolicyKey, StoragePolicy> policies;

    public FileSystemFileStoragePolicyResolver(List<StoragePolicy> configuredPolicies) {
        Objects.requireNonNull(configuredPolicies, "configuredPolicies");
        Map<PolicyKey, StoragePolicy> indexed = new HashMap<>();
        for (StoragePolicy policy : configuredPolicies) {
            Objects.requireNonNull(policy, "configured policy");
            PolicyKey key = new PolicyKey(policy.tenantId(), policy.policyId());
            if (indexed.putIfAbsent(key, policy) != null) {
                throw new IllegalArgumentException("Duplicate tenant-scoped file storage policy");
            }
        }
        this.policies = Map.copyOf(indexed);
    }

    @Override
    public ResolvedFileStoragePolicy resolve(String tenantId, String storagePolicyId) throws IOException {
        if (tenantId == null || tenantId.isBlank() || storagePolicyId == null || storagePolicyId.isBlank()) {
            throw new IllegalArgumentException("Tenant and storage policy identifiers must not be blank");
        }
        StoragePolicy policy = policies.get(new PolicyKey(tenantId, storagePolicyId));
        if (policy == null) {
            throw new IOException("No file storage policy is configured for this tenant");
        }
        return new Resolved(policy);
    }

    private static SecureDirectoryStream<Path> openSecureRoot(Path configuredRoot) throws IOException {
        if (!configuredRoot.isAbsolute()) {
            throw new IOException("Configured storage root must be absolute");
        }
        Path absolute = configuredRoot.normalize();
        Path filesystemRoot = absolute.getRoot();
        if (filesystemRoot == null) {
            throw new IOException("Configured storage root must resolve to an absolute filesystem path");
        }

        SecureDirectoryStream<Path> current = FileStoragePolicyResolver.ResolvedFileStoragePolicy
                .requireSecure(Files.newDirectoryStream(filesystemRoot));
        try {
            for (Path component : absolute) {
                String segment = component.toString();
                if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                    throw new IOException("Configured storage root contains an invalid path component");
                }
                DirectoryStream<Path> next = current.newDirectoryStream(
                        absolute.getFileSystem().getPath(segment), LinkOption.NOFOLLOW_LINKS);
                if (!(next instanceof SecureDirectoryStream<?> secure)) {
                    next.close();
                    throw new IOException("Filesystem provider lost secure directory handle support");
                }
                @SuppressWarnings("unchecked")
                SecureDirectoryStream<Path> typed = (SecureDirectoryStream<Path>) secure;
                SecureDirectoryStream<Path> parent = current;
                current = typed;
                parent.close();
            }
            return current;
        } catch (IOException | RuntimeException failure) {
            try {
                current.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    public record StoragePolicy(String tenantId, String policyId, Path root,
                                long maxFileBytes, int maxMessagesPerPoll,
                                boolean readAllowed, boolean writeAllowed) {
        public StoragePolicy {
            if (tenantId == null || tenantId.isBlank()) {
                throw new IllegalArgumentException("tenantId must not be blank");
            }
            if (policyId == null || !policyId.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
                throw new IllegalArgumentException("policyId has an invalid format");
            }
            Objects.requireNonNull(root, "root");
            if (!root.isAbsolute()) {
                throw new IllegalArgumentException("Storage policy root must be an absolute path");
            }
            if (maxFileBytes < 1 || maxFileBytes > 1_073_741_824L) {
                throw new IllegalArgumentException("maxFileBytes must be between 1 and 1073741824");
            }
            if (maxMessagesPerPoll < 1 || maxMessagesPerPoll > 10_000) {
                throw new IllegalArgumentException("maxMessagesPerPoll must be between 1 and 10000");
            }
            if (!readAllowed && !writeAllowed) {
                throw new IllegalArgumentException("Storage policy must allow at least one operation");
            }
        }
    }

    private record PolicyKey(String tenantId, String policyId) {
    }

    private static final class Resolved implements ResolvedFileStoragePolicy {
        private final StoragePolicy policy;

        private Resolved(StoragePolicy policy) {
            this.policy = policy;
        }

        @Override
        public SecureDirectoryStream<Path> openRoot() throws IOException {
            return openSecureRoot(policy.root());
        }

        @Override
        public java.nio.file.FileSystem fileSystem() {
            return policy.root().getFileSystem();
        }

        @Override
        public long maxFileBytes() {
            return policy.maxFileBytes();
        }

        @Override
        public int maxMessagesPerPoll() {
            return policy.maxMessagesPerPoll();
        }

        @Override
        public boolean readAllowed() {
            return policy.readAllowed();
        }

        @Override
        public boolean writeAllowed() {
            return policy.writeAllowed();
        }
    }
}
