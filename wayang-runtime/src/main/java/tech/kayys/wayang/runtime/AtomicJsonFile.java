package tech.kayys.wayang.runtime;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;

import tech.kayys.wayang.runtime.json.Json;

/**
 * One JSON document in one file, replaced atomically: the new content goes to a temporary file next to it (owner-only where the file
 * system supports that), is fsynced, and is renamed over the old file, so a crash leaves the old or the new file and never half of one.
 */
final class AtomicJsonFile {

    private AtomicJsonFile() {
    }

    /** @throws IOException when the file cannot be written; the temporary file is removed */
    static void write(Path file, Object doc) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        byte[] bytes = Json.write(doc).getBytes(StandardCharsets.UTF_8);
        try {
            Files.deleteIfExists(tmp);
            try {
                Files.createFile(tmp, java.nio.file.attribute.PosixFilePermissions
                        .asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            } catch (UnsupportedOperationException notPosix) {
                Files.createFile(tmp);
            }
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ch.write(ByteBuffer.wrap(bytes));
                ch.force(true);
            }
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** @return the parsed document, or null when the file does not exist */
    static Object read(Path file) throws IOException {
        if (!Files.exists(file)) {
            return null;
        }
        return Json.read(Files.readString(file, StandardCharsets.UTF_8));
    }
}
