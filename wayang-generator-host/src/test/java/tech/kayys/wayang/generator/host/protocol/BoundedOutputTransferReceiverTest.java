package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.generator.spi.OutputReceipt;
import tech.kayys.wayang.generator.spi.OutputSink;
import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BoundedOutputTransferReceiverTest {
    private static PlannedOutput output(String path) {
        return new PlannedOutput(path, "source", PlannedOutput.Ownership.GENERATED,
                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
    }

    @Test
    void commitsOnlyCompleteBoundedTransferAndReturnsHostReceipt() throws Exception {
        ByteArrayOutputStream persisted = new ByteArrayOutputStream();
        OutputSink sink = (planned, input) -> {
            input.transferTo(persisted);
            return new OutputReceipt(planned.relativePath(), planned.artifactKind(),
                    "a".repeat(64), persisted.size());
        };
        BoundedOutputTransferReceiver receiver = new BoundedOutputTransferReceiver(
                sink, new BoundedOutputTransferReceiver.Limits(12, 12, 4));
        UUID id = UUID.randomUUID();
        receiver.begin(id, output("src/Main.java"));
        receiver.acceptChunk(id, "class ".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        receiver.acceptChunk(id, "A{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        OutputReceipt receipt = receiver.end(id);
        assertEquals("src/Main.java", receipt.relativePath());
        assertEquals("class A{}", persisted.toString(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(9, receiver.receivedBytes());
    }

    @Test
    void rejectsWrongCorrelationAndOversizedOutput() throws Exception {
        BoundedOutputTransferReceiver receiver = new BoundedOutputTransferReceiver(
                (planned, input) -> fail("must not persist"),
                new BoundedOutputTransferReceiver.Limits(4, 8, 2));
        UUID id = UUID.randomUUID();
        receiver.begin(id, output("src/Main.java"));
        assertThrows(IllegalStateException.class, () -> receiver.acceptChunk(UUID.randomUUID(), new byte[]{1}));
        assertThrows(IOException.class, () -> receiver.acceptChunk(id, new byte[5]));
    }

    @Test
    void clearsTransferAfterSinkFailure() throws Exception {
        BoundedOutputTransferReceiver receiver = new BoundedOutputTransferReceiver(
                (planned, input) -> { throw new IOException("sink rejected"); },
                new BoundedOutputTransferReceiver.Limits(8, 8, 2));
        UUID id = UUID.randomUUID();
        receiver.begin(id, output("src/Main.java"));
        receiver.acceptChunk(id, new byte[]{1});
        assertThrows(IOException.class, () -> receiver.end(id));
        assertEquals(0, receiver.receivedBytes());
    }
}
