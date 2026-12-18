package tech.kayys.wayang.adapter.gamelan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WaitDurabilityTest {

    @Test
    void redispatchIsTheDefault() {
        assertEquals(WaitDurability.REDISPATCH, WaitDurability.parse(null));
        assertEquals(WaitDurability.REDISPATCH, WaitDurability.parse(" "));
        assertEquals(WaitDurability.REDISPATCH, WaitDurability.parse("Redispatch"));
    }

    @Test
    void noneIsAChoice() {
        assertEquals(WaitDurability.NONE, WaitDurability.parse("none"));
    }

    @Test
    void nativeIsAChoice() {
        assertEquals(WaitDurability.NATIVE, WaitDurability.parse("native"));
        assertEquals(WaitDurability.NATIVE, WaitDurability.parse(" Native "));
    }

    @Test
    void aModeThatIsNotOfferedIsRefusedNotIgnored() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> WaitDurability.parse("tickets"));
        assertTrue(e.getMessage().contains(WaitDurability.ENV) && e.getMessage().contains("not offered") && e.getMessage().contains("native"));
    }

    @Test
    void anUnknownValueNamesTheVariableNotTheValue() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> WaitDurability.parse("sometimes"));
        assertTrue(e.getMessage().contains(WaitDurability.ENV));
        assertFalse(e.getMessage().contains("sometimes"));
    }
}
