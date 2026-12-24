package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LinuxProcStatParserTest {
    private final LinuxProcStatParser parser = new LinuxProcStatParser();

    @Test
    void extractsStartTimeWhenCommandContainsSpacesAndClosingParentheses() {
        String[] fields = new String[20];
        fields[0] = "S";
        for (int i = 1; i < fields.length; i++) fields[i] = Integer.toString(i + 10);
        fields[19] = "987654";
        var identity = parser.parse("4321 (worker ) with spaces) " + String.join(" ", fields), 4321);
        assertEquals(4321, identity.pid());
        assertEquals(987654, identity.startTimeTicks());
    }

    @Test
    void acceptsTheTrailingNewlinePresentInProcfsStatFiles() {
        String[] fields = new String[20];
        java.util.Arrays.fill(fields, "1");
        fields[0] = "S";
        fields[19] = "987654";
        var identity = parser.parse("4321 (worker) " + String.join(" ", fields) + "\n", 4321);
        assertEquals(4321, identity.pid());
        assertEquals(987654, identity.startTimeTicks());
    }

    @Test
    void rejectsEmbeddedAndRepeatedNewlines() {
        String[] fields = new String[20];
        java.util.Arrays.fill(fields, "1");
        fields[0] = "S";
        fields[19] = "987654";
        String record = "4321 (worker) " + String.join(" ", fields);
        assertThrows(IllegalArgumentException.class, () -> parser.parse(record + "\n\n", 4321));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(record + "\nextra", 4321));
    }

    @Test
    void rejectsPidMismatchAndMissingStartTime() {
        String record = "4321 (worker) S 1 2 3";
        assertThrows(IllegalArgumentException.class, () -> parser.parse(record, 4322));
        assertThrows(IllegalArgumentException.class, () -> parser.parse(record, 4321));
    }

    @Test
    void rejectsNonDecimalAndZeroStartTime() {
        String[] fields = new String[20];
        java.util.Arrays.fill(fields, "1");
        fields[0] = "S";
        fields[19] = "0";
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("4321 (worker) " + String.join(" ", fields), 4321));
        fields[19] = "1x";
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("4321 (worker) " + String.join(" ", fields), 4321));
    }
}
