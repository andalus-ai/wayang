package tech.kayys.wayang.integration.camel.storage;

import tech.kayys.wayang.integration.ir.FileEndpointConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * File operations rooted in an operator-authorized SecureDirectoryStream.
 *
 * Every path component is traversed relative to an open directory handle with
 * NOFOLLOW_LINKS. This class intentionally refuses providers without secure
 * directory streams and never converts an IR-relative path into a host absolute path.
 */
public final class ConfinedFileStore {
    private static final int BUFFER_SIZE = 16 * 1024;
    private static final int MAX_DIRECTORY_ENTRIES_SCANNED = 100_000;

    private final FileStoragePolicyResolver resolver;

    public ConfinedFileStore(FileStoragePolicyResolver resolver) {
        this.resolver = java.util.Objects.requireNonNull(resolver, "resolver");
    }


    /** Resolves and validates the policy, root handle and configured relative directory before route activation. */
    public void validate(String tenantId, FileEndpointConfiguration configuration) throws IOException {
        requireOperation(configuration, configuration.operation());
        if (configuration.moveAfterRead()) {
            throw new IOException("moveAfterRead requires an explicit archive policy and is not enabled yet");
        }
        try (var policy = resolver.resolve(tenantId, configuration.storagePolicyId());
             var root = policy.openRoot();
             var directory = openDirectory(root, configuration.relativeDirectory(), policy.fileSystem())) {
            enforcePolicy(policy, configuration, configuration.operation());
        }
    }

    /** Lists matching regular files, in provider iteration order, up to the configured poll limit. */
    public List<String> list(String tenantId, FileEndpointConfiguration configuration) throws IOException {
        return list(tenantId, configuration, ignored -> true);
    }

    /** Lists matching files accepted by the caller's bounded de-duplication predicate. */
    public List<String> list(String tenantId, FileEndpointConfiguration configuration,
                             Predicate<String> include) throws IOException {
        requireOperation(configuration, FileEndpointConfiguration.Operation.READ);
        java.util.Objects.requireNonNull(include, "include");
        if (configuration.moveAfterRead()) {
            throw new IOException("moveAfterRead requires an explicit archive policy and is not enabled yet");
        }
        try (var policy = resolver.resolve(tenantId, configuration.storagePolicyId());
             var root = policy.openRoot();
             var directory = openDirectory(root, configuration.relativeDirectory(), policy.fileSystem())) {
            enforcePolicy(policy, configuration, FileEndpointConfiguration.Operation.READ);
            var matcher = policy.fileSystem().getPathMatcher("glob:" + configuration.fileNamePattern());
            List<String> result = new ArrayList<>(configuration.maxMessagesPerPoll());
            int scanned = 0;
            for (Path entry : directory.current()) {
                if (++scanned > MAX_DIRECTORY_ENTRIES_SCANNED) {
                    throw new IOException("Directory scan exceeds the configured safety ceiling");
                }
                Path name = entry.getFileName();
                if (name == null || isTemporaryName(name) || !matcher.matches(name)) {
                    continue;
                }
                BasicFileAttributes attributes = attributes(directory.current(), name);
                if (attributes.isRegularFile() && !attributes.isSymbolicLink()
                        && include.test(name.toString())) {
                    result.add(name.toString());
                    if (result.size() == configuration.maxMessagesPerPoll()) {
                        break;
                    }
                }
            }
            return List.copyOf(result);
        }
    }

    /** Copies one matching regular file to the caller's stream with a strict byte ceiling. */
    public long read(String tenantId, FileEndpointConfiguration configuration,
                     String fileName, OutputStream target) throws IOException {
        requireOperation(configuration, FileEndpointConfiguration.Operation.READ);
        if (configuration.moveAfterRead()) {
            throw new IOException("moveAfterRead requires an explicit archive policy and is not enabled yet");
        }
        Path name;
        java.util.Objects.requireNonNull(target, "target");
        try (var policy = resolver.resolve(tenantId, configuration.storagePolicyId());
             var root = policy.openRoot();
             var directory = openDirectory(root, configuration.relativeDirectory(), policy.fileSystem())) {
            enforcePolicy(policy, configuration, FileEndpointConfiguration.Operation.READ);
            name = validatedName(configuration, fileName, policy.fileSystem());
            BasicFileAttributes attributes = attributes(directory.current(), name);
            if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
                throw new IOException("Requested file is not a regular, non-symbolic file");
            }
            Set<OpenOption> options = new HashSet<>();
            options.add(StandardOpenOption.READ);
            options.add(LinkOption.NOFOLLOW_LINKS);
            try (SeekableByteChannel channel = directory.current().newByteChannel(name, options)) {
                ByteBuffer buffer = ByteBuffer.allocate(BUFFER_SIZE);
                long copied = 0;
                while (true) {
                    int read = channel.read(buffer);
                    if (read < 0) {
                        break;
                    }
                    if (read == 0) {
                        continue;
                    }
                    buffer.flip();
                    int count = buffer.remaining();
                    if (copied + count > configuration.maxFileBytes()) {
                        throw new IOException("File exceeds configured maxFileBytes");
                    }
                    target.write(buffer.array(), buffer.position(), count);
                    copied += count;
                    buffer.clear();
                }
                return copied;
            }
        }
    }

    /**
     * Publishes a new file only after the complete bounded payload has been written to
     * a unique temporary sibling and renamed through the secure directory handle.
     * Existing targets are never overwritten.
     */
    public long write(String tenantId, FileEndpointConfiguration configuration,
                      String fileName, InputStream source) throws IOException {
        requireOperation(configuration, FileEndpointConfiguration.Operation.WRITE);
        Path targetName;
        java.util.Objects.requireNonNull(source, "source");
        try (var policy = resolver.resolve(tenantId, configuration.storagePolicyId());
             var root = policy.openRoot();
             var directory = openDirectory(root, configuration.relativeDirectory(), policy.fileSystem())) {
            enforcePolicy(policy, configuration, FileEndpointConfiguration.Operation.WRITE);
            targetName = validatedName(configuration, fileName, policy.fileSystem());
            Path temporaryName = policy.fileSystem().getPath(".wayang-" + UUID.randomUUID() + ".part");
            Set<OpenOption> options = new HashSet<>();
            options.add(StandardOpenOption.CREATE_NEW);
            options.add(StandardOpenOption.WRITE);
            options.add(LinkOption.NOFOLLOW_LINKS);
            long written = 0;
            boolean published = false;
            Throwable primaryFailure = null;
            try {
                try (SeekableByteChannel channel = directory.current().newByteChannel(temporaryName, options)) {
                    byte[] bytes = new byte[BUFFER_SIZE];
                    int count;
                    while ((count = source.read(bytes)) != -1) {
                        if (count == 0) {
                            continue;
                        }
                        if (written + count > configuration.maxFileBytes()) {
                            throw new IOException("Payload exceeds configured maxFileBytes");
                        }
                        ByteBuffer buffer = ByteBuffer.wrap(bytes, 0, count);
                        while (buffer.hasRemaining()) {
                            channel.write(buffer);
                        }
                        written += count;
                    }
                }
                directory.current().move(temporaryName, directory.current(), targetName);
                published = true;
                return written;
            } catch (IOException | RuntimeException failure) {
                primaryFailure = failure;
                throw failure;
            } finally {
                if (!published) {
                    try {
                        directory.current().deleteFile(temporaryName);
                    } catch (IOException cleanupFailure) {
                        if (primaryFailure != null) {
                            primaryFailure.addSuppressed(cleanupFailure);
                        } else {
                            throw cleanupFailure;
                        }
                    }
                }
            }
        }
    }


    private static boolean isTemporaryName(Path name) {
        String value = name.toString();
        return value.startsWith(".wayang-") && value.endsWith(".part");
    }

    private static void enforcePolicy(FileStoragePolicyResolver.ResolvedFileStoragePolicy policy,
                                      FileEndpointConfiguration configuration,
                                      FileEndpointConfiguration.Operation operation) throws IOException {
        boolean permitted = operation == FileEndpointConfiguration.Operation.READ
                ? policy.readAllowed() : policy.writeAllowed();
        if (!permitted) {
            throw new IOException("Resolved storage policy does not permit this operation");
        }
        if (configuration.maxFileBytes() > policy.maxFileBytes()
                || configuration.maxMessagesPerPoll() > policy.maxMessagesPerPoll()) {
            throw new IOException("Endpoint resource limits exceed the resolved storage policy");
        }
    }

    private static void requireOperation(FileEndpointConfiguration configuration,
                                         FileEndpointConfiguration.Operation expected) {
        java.util.Objects.requireNonNull(configuration, "configuration");
        if (configuration.operation() != expected) {
            throw new IllegalArgumentException("File endpoint operation does not permit this action");
        }
    }

    private static Path validatedName(FileEndpointConfiguration configuration, String value, java.nio.file.FileSystem fileSystem) throws IOException {
        if (value == null || value.isBlank()) {
            throw new IOException("File name must not be blank");
        }
        Path name = fileSystem.getPath(value);
        if (name.isAbsolute() || name.getNameCount() != 1 || !name.toString().equals(value)
                || ".".equals(value) || "..".equals(value) || value.contains("/") || value.contains("\\")) {
            throw new IOException("File name must be a single relative path component");
        }
        if (!fileSystem.getPathMatcher("glob:" + configuration.fileNamePattern()).matches(name)) {
            throw new IOException("File name does not match the configured filename pattern");
        }
        return name;
    }

    private static BasicFileAttributes attributes(SecureDirectoryStream<Path> directory, Path name)
            throws IOException {
        BasicFileAttributeView view = directory.getFileAttributeView(name,
                BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IOException("Filesystem provider does not expose basic file attributes");
        }
        return view.readAttributes();
    }

    private static DirectoryChain openDirectory(SecureDirectoryStream<Path> root, String relative, java.nio.file.FileSystem fileSystem)
            throws IOException {
        List<SecureDirectoryStream<Path>> opened = new ArrayList<>();
        SecureDirectoryStream<Path> current = root;
        try {
            if (relative != null && !relative.isBlank()) {
                for (String segment : relative.split("/")) {
                    if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)
                            || segment.contains("\\")) {
                        throw new IOException("Invalid relative storage directory segment");
                    }
                    DirectoryStream<Path> child = current.newDirectoryStream(
                            fileSystem.getPath(segment), LinkOption.NOFOLLOW_LINKS);
                    if (!(child instanceof SecureDirectoryStream<?> secure)) {
                        child.close();
                        throw new IOException("Filesystem provider lost secure directory handle support");
                    }
                    @SuppressWarnings("unchecked")
                    SecureDirectoryStream<Path> typed = (SecureDirectoryStream<Path>) secure;
                    opened.add(typed);
                    current = typed;
                }
            }
            return new DirectoryChain(root, opened);
        } catch (IOException | RuntimeException failure) {
            closeReverse(opened, failure);
            throw failure;
        }
    }

    private static void closeReverse(List<SecureDirectoryStream<Path>> streams, Throwable primary)
            throws IOException {
        IOException closeFailure = null;
        for (int i = streams.size() - 1; i >= 0; i--) {
            try {
                streams.get(i).close();
            } catch (IOException exception) {
                if (closeFailure == null) closeFailure = exception;
                else closeFailure.addSuppressed(exception);
            }
        }
        if (closeFailure != null) {
            if (primary != null) primary.addSuppressed(closeFailure);
            else throw closeFailure;
        }
    }

    private static final class DirectoryChain implements AutoCloseable {
        private final SecureDirectoryStream<Path> root;
        private final List<SecureDirectoryStream<Path>> children;

        private DirectoryChain(SecureDirectoryStream<Path> root, List<SecureDirectoryStream<Path>> children) {
            this.root = root;
            this.children = List.copyOf(children);
        }

        private SecureDirectoryStream<Path> current() {
            return children.isEmpty() ? root : children.get(children.size() - 1);
        }

        @Override
        public void close() throws IOException {
            closeReverse(children, null);
        }
    }
}
