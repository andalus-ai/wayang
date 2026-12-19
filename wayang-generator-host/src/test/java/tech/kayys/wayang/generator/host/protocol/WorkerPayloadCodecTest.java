package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WorkerPayloadCodecTest {
    @Test
    void roundTripsTypedWorkerPayloads() {
        var hello = new WorkerPayloadCodec.Hello("tech.kayys.quarkus", "1.2.0");
        assertEquals(hello, WorkerPayloadCodec.decodeHello(WorkerPayloadCodec.encodeHello(hello)));
        var output = new WorkerPayloadCodec.OutputBegin("src/Main.java", "source.java");
        assertEquals(output, WorkerPayloadCodec.decodeOutputBegin(WorkerPayloadCodec.encodeOutputBegin(output)));
        var diagnostic = new WorkerPayloadCodec.Diagnostic("provider.warning", "Generated with defaults");
        assertEquals(diagnostic, WorkerPayloadCodec.decodeDiagnostic(WorkerPayloadCodec.encodeDiagnostic(diagnostic)));
    }

    @Test
    void rejectsUnsupportedVersionTrailingBytesTruncationAndMalformedUtf8() {
        assertThrows(IllegalArgumentException.class, () -> WorkerPayloadCodec.decodeHello(new byte[]{2}));
        byte[] valid = WorkerPayloadCodec.encodeHello(new WorkerPayloadCodec.Hello("tech.kayys.provider", "1.0.0"));
        byte[] trailing = java.util.Arrays.copyOf(valid, valid.length + 1);
        assertThrows(IllegalArgumentException.class, () -> WorkerPayloadCodec.decodeHello(trailing));
        assertThrows(IllegalArgumentException.class,
                () -> WorkerPayloadCodec.decodeHello(java.util.Arrays.copyOf(valid, valid.length - 1)));
        byte[] malformed = {1, 0, 2, (byte) 0xC3, 0, 3, '1', '.', '0'};
        assertThrows(IllegalArgumentException.class, () -> WorkerPayloadCodec.decodeHello(malformed));
    }

    @Test
    void rejectsOversizedFieldsAndInvalidIdentifiers() {
        String tooLong = "x".repeat(WorkerPayloadCodec.MAX_FIELD_BYTES + 1);
        assertThrows(IllegalArgumentException.class, () -> WorkerPayloadCodec.encodeHello(
                new WorkerPayloadCodec.Hello("tech.kayys.provider", tooLong)));
        assertThrows(IllegalArgumentException.class,
                () -> new WorkerPayloadCodec.Hello("../provider", "1.0.0"));
        assertThrows(IllegalArgumentException.class, () -> WorkerPayloadCodec.encodeDiagnostic(
                new WorkerPayloadCodec.Diagnostic("provider.error", new String(new char[]{(char) 0xD800}))));
    }

    @Test
    void resolvesOnlyExactPlannedPathAndArtifactKind() {
        PlannedOutput planned = new PlannedOutput("src/Main.java", "source.java",
                PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
        AuthorizedOutputCatalog catalog = new AuthorizedOutputCatalog(List.of(planned));
        assertSame(planned, catalog.resolve(new WorkerPayloadCodec.OutputBegin("src/Main.java", "source.java")));
        assertThrows(IllegalArgumentException.class,
                () -> catalog.resolve(new WorkerPayloadCodec.OutputBegin("../pom.xml", "source.java")));
        assertThrows(IllegalArgumentException.class,
                () -> catalog.resolve(new WorkerPayloadCodec.OutputBegin("src/Main.java", "binary.jar")));
    }

    @Test
    void rejectsCaseFoldedDuplicatePlanPaths() {
        PlannedOutput first = new PlannedOutput("src/Main.java", "source.java",
                PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
        PlannedOutput second = new PlannedOutput("SRC/main.java", "source.java",
                PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
        assertThrows(IllegalArgumentException.class, () -> new AuthorizedOutputCatalog(List.of(first, second)));
    }
}
