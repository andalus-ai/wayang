package tech.kayys.wayang.rest.management;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Durable record of successfully applied commands, keyed by commandId and idempotencyKey, so
 * at-least-once redelivery after a crash replays the stored digest instead of re-applying.
 * Only successes are recorded; failures may be retried by the Console.
 */
public final class DeploymentLedger {
    private final Path dir;

    public DeploymentLedger(Path dir) throws IOException {
        this.dir = Files.createDirectories(dir);
    }

    public Optional<String> applied(String commandId, String idempotencyKey) throws IOException {
        for (String key : new String[] {commandId, idempotencyKey}) {
            Path f = file(key);
            if (key != null && Files.isRegularFile(f)) return Optional.of(Files.readString(f, StandardCharsets.UTF_8).strip());
        }
        return Optional.empty();
    }

    public void record(String commandId, String idempotencyKey, String digest) throws IOException {
        for (String key : new String[] {commandId, idempotencyKey}) {
            if (key == null) continue;
            Path tmp = Files.createTempFile(dir, ".l-", ".tmp");
            Files.writeString(tmp, digest, StandardCharsets.UTF_8);
            Files.move(tmp, file(key), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Path file(String key) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(String.valueOf(key).getBytes(StandardCharsets.UTF_8));
            return dir.resolve(HexFormat.of().formatHex(h));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
