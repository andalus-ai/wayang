package tech.kayys.wayang.integration.spi.runtime;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuntimeDescriptorTest {

    @Test
    void compatibilityConstructorAssignsDistinctConcreteInstanceIds() {
        var first = new RuntimeDescriptor("logical-runtime", "test-engine", "1", Set.of());
        var second = new RuntimeDescriptor("logical-runtime", "test-engine", "1", Set.of());

        assertEquals("logical-runtime", first.runtimeId());
        assertNotEquals(first.instanceId(), second.instanceId());
        assertTrue(first.instanceId().length() <= 128);
    }

    @Test
    void explicitProviderInstanceIdIsPreserved() {
        var descriptor = new RuntimeDescriptor(
                "logical-runtime", "test-engine", "1", Set.of("lifecycle:inspect"), "provider-instance-42");

        assertEquals("provider-instance-42", descriptor.instanceId());
    }

    @Test
    void rejectsInvalidConcreteInstanceIds() {
        assertThrows(IllegalArgumentException.class,
                () -> new RuntimeDescriptor("logical-runtime", "test-engine", "1", Set.of(), " "));
        assertThrows(IllegalArgumentException.class,
                () -> new RuntimeDescriptor("logical-runtime", "test-engine", "1", Set.of(), "x".repeat(129)));
        assertThrows(IllegalArgumentException.class,
                () -> new RuntimeDescriptor("logical-runtime", "test-engine", "1", Set.of(), "line\nbreak"));
    }
}
