package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolStateMachineTest {
    private ProtocolFrame frame(ProtocolFrameType type, UUID id) {
        return new ProtocolFrame(1, type, id, new byte[0]);
    }

    @Test
    void requiresHandshakeBeforeGenerationAndCompletion() {
        // a frame out of order is a protocol violation: it fails the machine for good, so the happy path below needs a fresh one
        ProtocolStateMachine premature = new ProtocolStateMachine();
        assertThrows(IllegalStateException.class, premature::generationStarted);
        assertEquals(ProtocolStateMachine.State.FAILED, premature.state());
        assertThrows(IllegalStateException.class, () -> premature.acceptHello(frame(ProtocolFrameType.HELLO, UUID.randomUUID())));
        ProtocolStateMachine machine = new ProtocolStateMachine();
        machine.acceptHello(frame(ProtocolFrameType.HELLO, UUID.randomUUID()));
        machine.generationStarted();
        machine.acceptComplete(frame(ProtocolFrameType.COMPLETE, UUID.randomUUID()));
        machine.requireSuccessfulCompletion();
        assertEquals(ProtocolStateMachine.State.COMPLETED, machine.state());
    }

    @Test
    void correlatesOutputFramesAndRejectsIncompleteTerminal() {
        ProtocolStateMachine machine = new ProtocolStateMachine();
        machine.acceptHello(frame(ProtocolFrameType.HELLO, UUID.randomUUID()));
        machine.generationStarted();
        UUID transfer = UUID.randomUUID();
        machine.acceptOutputBegin(frame(ProtocolFrameType.OUTPUT_BEGIN, transfer));
        machine.acceptOutputChunk(frame(ProtocolFrameType.OUTPUT_CHUNK, transfer));
        assertThrows(IllegalStateException.class,
                () -> machine.acceptComplete(frame(ProtocolFrameType.COMPLETE, UUID.randomUUID())));
        assertEquals(ProtocolStateMachine.State.FAILED, machine.state());
    }

    @Test
    void rejectsReusedTransferIdsAndFramesAfterCompletion() {
        ProtocolStateMachine machine = new ProtocolStateMachine();
        machine.acceptHello(frame(ProtocolFrameType.HELLO, UUID.randomUUID()));
        machine.generationStarted();
        UUID transfer = UUID.randomUUID();
        machine.acceptOutputBegin(frame(ProtocolFrameType.OUTPUT_BEGIN, transfer));
        machine.acceptOutputEnd(frame(ProtocolFrameType.OUTPUT_END, transfer));
        assertThrows(IllegalStateException.class,
                () -> machine.acceptOutputBegin(frame(ProtocolFrameType.OUTPUT_BEGIN, transfer)));
        assertEquals(ProtocolStateMachine.State.FAILED, machine.state());
    }
}
