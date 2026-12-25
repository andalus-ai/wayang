package tech.kayys.wayang.management.client;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ManagementCredentialFileTest {
    @TempDir Path directory;

    @Test
    void atomicallySavesLoadsAndClearsOwnerOnlyCredential() throws Exception {
        Path credential = directory.resolve("secrets/registration-token");
        ManagementCredentialFile file = new ManagementCredentialFile(credential);

        assertEquals(Optional.empty(), file.load());
        file.save("registration-secret");

        assertEquals(Optional.of("registration-secret"), file.load());
        try {
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(credential));
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX filesystems require equivalent deployment ACLs.
        }

        file.clear();
        assertEquals(Optional.empty(), file.load());
    }

    @Test
    void rejectsBlankMultilineAndSymbolicLinkCredentials() throws Exception {
        ManagementCredentialFile file = new ManagementCredentialFile(directory.resolve("registration-token"));
        assertThrows(IllegalArgumentException.class, () -> file.save(" "));
        assertThrows(IllegalArgumentException.class, () -> file.save("secret\nsecond-line"));
        assertThrows(IllegalArgumentException.class, () -> file.save("secret\rsecond-line"));

        Path target = directory.resolve("target");
        Files.writeString(target, "do-not-read");
        Path link = directory.resolve("linked-token");
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
            return;
        }
        assertThrows(java.io.IOException.class, () -> new ManagementCredentialFile(link).load());
        assertThrows(java.io.IOException.class, () -> new ManagementCredentialFile(link).save("replacement"));
    }

    @Test
    void installCredentialReadsStdinAndNeverPrintsBearer() throws Exception {
        String bearer = "new-registration-secret";
        ByteArrayInputStream input = new ByteArrayInputStream((bearer + "\n").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();

        int exit = RuntimeManagementEnrollmentTool.run(
                new String[] { "install-credential", "--credential-file", directory.resolve("token").toString() },
                input, new PrintStream(stdout), new PrintStream(stderr));

        assertEquals(0, exit, stderr.toString(StandardCharsets.UTF_8));
        assertEquals(Optional.of(bearer), new ManagementCredentialFile(directory.resolve("token")).load());
        assertFalse(stdout.toString(StandardCharsets.UTF_8).contains(bearer));
        assertFalse(stderr.toString(StandardCharsets.UTF_8).contains(bearer));
    }

    @Test
    void enrollmentRejectsPlainHttpBeforeReadingOneTimeToken() {
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        int exit = RuntimeManagementEnrollmentTool.run(new String[] {
                "enroll", "--endpoint", "http://console.example.com",
                "--credential-file", directory.resolve("token").toString(),
                "--instance-id", "runtime-1", "--runtime-version", "1.0.0"
        }, new ByteArrayInputStream(new byte[0]), new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(stderr));

        assertEquals(2, exit);
        assertTrue(stderr.toString(StandardCharsets.UTF_8).contains("must use HTTPS"));
    }

    @Test
    void installCredentialRejectsMultipleLinesInsteadOfSilentlyTruncatingSecret() throws Exception {
        Path credential = directory.resolve("token");
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();

        int exit = RuntimeManagementEnrollmentTool.run(
                new String[] { "install-credential", "--credential-file", credential.toString() },
                new ByteArrayInputStream("first-line\nsecond-line\n".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(stderr));

        assertEquals(2, exit);
        assertTrue(stderr.toString(StandardCharsets.UTF_8).contains("single line"));
        assertEquals(Optional.empty(), new ManagementCredentialFile(credential).load());
    }

    @Test
    void installCredentialAcceptsOneTrailingCarriageReturnLineFeed() throws Exception {
        Path credential = directory.resolve("token");
        int exit = RuntimeManagementEnrollmentTool.run(
                new String[] { "install-credential", "--credential-file", credential.toString() },
                new ByteArrayInputStream("single-token\r\n".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream()));

        assertEquals(0, exit);
        assertEquals(Optional.of("single-token"), new ManagementCredentialFile(credential).load());
    }

}
