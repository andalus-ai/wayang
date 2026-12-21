package tech.kayys.wayang.generator.host.protocol;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GeneratorLifecycleStateMachineTest {
    @Test
    void requiresValidationAfterGenerationBeforeResultCanBeAccepted() {
        UUID attempt = UUID.randomUUID();
        GeneratorLifecycleStateMachine machine = new GeneratorLifecycleStateMachine();
        machine.acceptHello(attempt);
        machine.startGeneration();
        machine.generationCompleted(attempt);
        assertEquals(GeneratorLifecycleStateMachine.State.GENERATED, machine.state());
        GeneratorLifecycleStateMachine unvalidated = new GeneratorLifecycleStateMachine();
        unvalidated.acceptHello(attempt);
        unvalidated.startGeneration();
        unvalidated.generationCompleted(attempt);
        assertThrows(IllegalStateException.class, unvalidated::requireValidated);
        assertEquals(GeneratorLifecycleStateMachine.State.FAILED, unvalidated.state());
        machine.startValidation();
        machine.validationCompleted(attempt, new LifecyclePayloadCodec.ValidationResult(true, List.of()));
        machine.requireValidated();
        assertEquals(GeneratorLifecycleStateMachine.State.VALIDATED, machine.state());
    }

    @Test
    void invalidValidationIsTerminalAndCannotBeApplied() {
        UUID attempt = UUID.randomUUID();
        GeneratorLifecycleStateMachine machine = new GeneratorLifecycleStateMachine();
        machine.acceptHello(attempt);
        machine.startGeneration();
        machine.generationCompleted(attempt);
        machine.startValidation();
        machine.validationCompleted(attempt, new LifecyclePayloadCodec.ValidationResult(false, List.of(
                new LifecyclePayloadCodec.ValidationDiagnostic("error", "output.invalid", "Rejected"))));
        assertEquals(GeneratorLifecycleStateMachine.State.FAILED, machine.state());
        assertThrows(IllegalStateException.class, machine::requireValidated);
    }

    @Test
    void rejectsMismatchedCorrelationAndIncompleteOutputTransfer() {
        UUID attempt = UUID.randomUUID();
        GeneratorLifecycleStateMachine machine = new GeneratorLifecycleStateMachine();
        machine.acceptHello(attempt);
        machine.startGeneration();
        UUID transfer = UUID.randomUUID();
        machine.beginOutput(transfer);
        assertThrows(IllegalStateException.class, () -> machine.generationCompleted(attempt));
        assertEquals(GeneratorLifecycleStateMachine.State.FAILED, machine.state());

        GeneratorLifecycleStateMachine second = new GeneratorLifecycleStateMachine();
        second.acceptHello(attempt);
        second.startGeneration();
        assertThrows(IllegalStateException.class, () -> second.generationCompleted(UUID.randomUUID()));
        assertEquals(GeneratorLifecycleStateMachine.State.FAILED, second.state());
    }

    @Test
    void cancellationIsExplicitAndRequiresTermination() {
        GeneratorLifecycleStateMachine machine = new GeneratorLifecycleStateMachine();
        machine.acceptHello(UUID.randomUUID());
        machine.startGeneration();
        machine.requestCancellation();
        assertEquals(GeneratorLifecycleStateMachine.State.CANCEL_REQUESTED, machine.state());
        machine.terminated();
        assertEquals(GeneratorLifecycleStateMachine.State.TERMINATED, machine.state());
    }
}
