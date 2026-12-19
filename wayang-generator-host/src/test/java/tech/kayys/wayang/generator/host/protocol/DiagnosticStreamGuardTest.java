package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticStreamGuardTest {
    @Test
    void redactsCredentialFormsBeforeForwarding() {
        DiagnosticStreamGuard guard = new DiagnosticStreamGuard(new DiagnosticStreamGuard.Limits(10, 4096, 1024));
        List<WorkerPayloadCodec.Diagnostic> received = new ArrayList<>();

        assertTrue(guard.accept(new WorkerPayloadCodec.Diagnostic("provider.warning",
                "Authorization: Bearer abc.def; password=hunter2; https://alice:secret@example.test/path"),
                received::add));

        String message = received.getFirst().message();
        assertFalse(message.contains("abc.def"));
        assertFalse(message.contains("hunter2"));
        assertFalse(message.contains("alice:secret"));
        assertTrue(message.contains("[REDACTED]"));
    }

    @Test
    void enforcesPerMessageAndAggregateUtf8BudgetsAndCountsDrops() {
        DiagnosticStreamGuard guard = new DiagnosticStreamGuard(new DiagnosticStreamGuard.Limits(2, 18, 8));
        List<WorkerPayloadCodec.Diagnostic> received = new ArrayList<>();

        assertTrue(guard.accept(new WorkerPayloadCodec.Diagnostic("provider.info", "éééééé"), received::add));
        assertTrue(guard.accept(new WorkerPayloadCodec.Diagnostic("provider.info", "more text"), received::add));
        assertFalse(guard.accept(new WorkerPayloadCodec.Diagnostic("provider.info", "third"), received::add));

        assertEquals(2, guard.acceptedCount());
        assertEquals(1, guard.droppedCount());
        assertTrue(guard.acceptedUtf8Bytes() <= 18);
        assertTrue(received.stream().allMatch(d ->
                d.message().getBytes(StandardCharsets.UTF_8).length <= 8));
    }

    @Test
    void rejectsInvalidLimits() {
        assertThrows(IllegalArgumentException.class,
                () -> new DiagnosticStreamGuard.Limits(0, 1, 1));
    }
}
