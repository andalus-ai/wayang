package tech.kayys.wayang.generator.host.store;

import tech.kayys.wayang.generator.planner.verification.VerificationReceipt;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;

/**
 * Content-addressed package store using bounded streaming, private temporary files,
 * atomic publication and digest-checked private snapshots. Existing content-addressed
 * objects are reused only after a full digest and byte-count recheck.
 *
 * This is a host storage primitive, not an OS sandbox. The store root must be writable
 * only by the trusted host identity; sandbox workers must receive snapshots through a
 * read-only mount or an equivalent isolation-backend guarantee.
 */
public final class FileSystemVerifiedPackageStore implements VerifiedPackageStore {
    private static final int BUFFER_SIZE = 32 * 1024;
    private static final Set<PosixFilePermission> PRIVATE_FILE =
            Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
    private static final Set<PosixFilePermission> READ_ONLY_FILE =
            Set.of(PosixFilePermission.OWNER_READ);
    private static final Set<PosixFilePermission> PRIVATE_DIRECTORY =
            Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE);

    private final Path root;
    private final long maxPackageBytes;
    private final Object[] digestLocks = new Object[256];

    public FileSystemVerifiedPackageStore(Path root, long maxPackageBytes) throws IOException {
        if (root == null) throw new NullPointerException("root");
        if (maxPackageBytes <= 0) throw new IllegalArgumentException("maxPackageBytes must be positive");
        Path absolute = root.toAbsolutePath().normalize();
        boolean rootExisted = Files.exists(absolute, LinkOption.NOFOLLOW_LINKS);
        if (rootExisted && Files.isSymbolicLink(absolute)) {
            throw new IOException("Package store root must not be a symbolic link");
        }
        Files.createDirectories(absolute);
        if (!Files.isDirectory(absolute, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Package store root must be a directory");
        }
        this.root = absolute.toRealPath(LinkOption.NOFOLLOW_LINKS);
        if (rootExisted) {
            requirePrivateDirectory(this.root);
        } else {
            setPermissions(this.root, PRIVATE_DIRECTORY);
        }
        this.maxPackageBytes = maxPackageBytes;
        for (int i = 0; i < digestLocks.length; i++) digestLocks[i] = new Object();
    }

    @Override
    public void store(VerificationReceipt receipt, InputStream content) throws IOException {
        requireReceipt(receipt);
        if (content == null) throw new NullPointerException("content");
        if (receipt.sizeBytes() > maxPackageBytes) {
            throw new PackageStoreException("Verified package exceeds configured size limit");
        }

        String digest = digestHex(receipt.verifiedDigest());
        Object lock = digestLocks[Math.floorMod(digest.hashCode(), digestLocks.length)];
        synchronized (lock) {
            Path target = packagePath(digest);
            rejectSymbolicLink(target);
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                verifyFile(target, receipt);
                return;
            }

            Path temporary = Files.createTempFile(root, ".package-", ".tmp");
            try {
                setPermissions(temporary, PRIVATE_FILE);
                HashResult result = copyAndHash(content, temporary);
                verifyResult(receipt, result);
                setPermissions(temporary, READ_ONLY_FILE);
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (FileAlreadyExistsException race) {
                    verifyFile(target, receipt);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    throw new PackageStoreException(
                            "Atomic package publication is not supported by the store filesystem", unsupported);
                }
                rejectSymbolicLink(target);
                verifyFile(target, receipt);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    @Override
    public VerifiedPackageSnapshot openSnapshot(VerificationReceipt receipt) throws IOException {
        requireReceipt(receipt);
        if (receipt.sizeBytes() > maxPackageBytes) {
            throw new PackageStoreException("Verified package exceeds configured size limit");
        }
        String digest = digestHex(receipt.verifiedDigest());
        Path source = packagePath(digest);
        rejectSymbolicLink(source);
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new PackageStoreException("Verified package is not present in the package store");
        }

        Path snapshot = Files.createTempFile(root, ".snapshot-", ".tmp");
        try {
            setPermissions(snapshot, PRIVATE_FILE);
            HashResult result;
            try (InputStream input = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS)) {
                result = copyAndHash(input, snapshot);
            }
            verifyResult(receipt, result);
            setPermissions(snapshot, READ_ONLY_FILE);
            return new VerifiedPackageSnapshot(receipt, snapshot);
        } catch (IOException | RuntimeException failure) {
            Files.deleteIfExists(snapshot);
            throw failure;
        }
    }

    private Path packagePath(String digest) throws IOException {
        Path directory = root.resolve("sha256").normalize();
        if (!directory.startsWith(root)) throw new PackageStoreException("Invalid package path");
        boolean existed = Files.exists(directory, LinkOption.NOFOLLOW_LINKS);
        Files.createDirectories(directory);
        if (Files.isSymbolicLink(directory)) {
            throw new PackageStoreException("Package digest directory must not be a symbolic link");
        }
        if (existed) {
            requirePrivateDirectory(directory);
        } else {
            setPermissions(directory, PRIVATE_DIRECTORY);
        }
        Path target = directory.resolve(digest).normalize();
        if (!target.getParent().equals(directory)) throw new PackageStoreException("Invalid package digest path");
        return target;
    }

    private void verifyFile(Path path, VerificationReceipt receipt) throws IOException {
        HashResult result;
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            result = hashOnly(input);
        }
        verifyResult(receipt, result);
    }

    private HashResult copyAndHash(InputStream input, Path target) throws IOException {
        MessageDigest digest = sha256();
        long count = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        try (var output = Files.newOutputStream(target,
                java.nio.file.StandardOpenOption.WRITE,
                java.nio.file.StandardOpenOption.TRUNCATE_EXISTING)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (read == 0) throw new IOException("Package input stream made no progress");
                if (count > maxPackageBytes - read) {
                    throw new PackageStoreException("Package exceeds configured streaming byte limit");
                }
                count += read;
                digest.update(buffer, 0, read);
                output.write(buffer, 0, read);
            }
        }
        return new HashResult("sha256:" + HexFormat.of().formatHex(digest.digest()), count);
    }

    private HashResult hashOnly(InputStream input) throws IOException {
        MessageDigest digest = sha256();
        long count = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (read == 0) throw new IOException("Stored package stream made no progress");
            if (count > maxPackageBytes - read) {
                throw new PackageStoreException("Stored package exceeds configured streaming byte limit");
            }
            count += read;
            digest.update(buffer, 0, read);
        }
        return new HashResult("sha256:" + HexFormat.of().formatHex(digest.digest()), count);
    }

    private void verifyResult(VerificationReceipt receipt, HashResult result) throws PackageStoreException {
        if (!receipt.verifiedDigest().equals(result.digest())) {
            throw new PackageStoreException("Package bytes do not match the verified SHA-256 digest");
        }
        if (receipt.sizeBytes() != result.sizeBytes()) {
            throw new PackageStoreException("Package byte count does not match the verification receipt");
        }
    }

    private void requireReceipt(VerificationReceipt receipt) throws PackageStoreException {
        if (receipt == null) throw new NullPointerException("receipt");
        if (receipt.sizeBytes() < 0 || receipt.sizeBytes() > maxPackageBytes) {
            throw new PackageStoreException("Invalid or oversized package verification receipt");
        }
        if (receipt.coordinate() == null
                || !receipt.coordinate().packageDigest().equals(receipt.verifiedDigest())) {
            throw new PackageStoreException("Verification receipt does not match its package coordinate");
        }
    }

    private static String digestHex(String digest) throws PackageStoreException {
        if (digest == null || !digest.matches("sha256:[a-f0-9]{64}")) {
            throw new PackageStoreException("Expected canonical SHA-256 package digest");
        }
        return digest.substring("sha256:".length());
    }

    private static void rejectSymbolicLink(Path path) throws PackageStoreException {
        if (Files.isSymbolicLink(path)) {
            throw new PackageStoreException("Package store paths must not be symbolic links");
        }
    }

    private static void requirePrivateDirectory(Path path) throws IOException {
        try {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS);
            if (permissions.contains(PosixFilePermission.GROUP_READ)
                    || permissions.contains(PosixFilePermission.GROUP_WRITE)
                    || permissions.contains(PosixFilePermission.GROUP_EXECUTE)
                    || permissions.contains(PosixFilePermission.OTHERS_READ)
                    || permissions.contains(PosixFilePermission.OTHERS_WRITE)
                    || permissions.contains(PosixFilePermission.OTHERS_EXECUTE)) {
                throw new IOException("Existing package store directory is accessible to group or others");
            }
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX ACLs must be secured by the operator.
        }
    }

    private static void setPermissions(Path path, Set<PosixFilePermission> permissions) throws IOException {
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX filesystems rely on the host-owned private store and sandbox read-only mount.
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    private record HashResult(String digest, long sizeBytes) {
    }
}
