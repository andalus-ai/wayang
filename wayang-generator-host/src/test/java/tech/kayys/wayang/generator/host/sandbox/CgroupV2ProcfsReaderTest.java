package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class CgroupV2ProcfsReaderTest {

    @Test
    void parsesStartTimeWhenCommandContainsSpacesAndClosingParentheses() {
        String stat = statRecord("worker process ) helper", 987654);
        assertEquals(987654, CgroupV2ProcfsReader.parseStartTimeTicks(stat));
    }

    @Test
    void rejectsMalformedOrOutOfRangeStartTime() {
        assertThrows(IllegalArgumentException.class,
                () -> CgroupV2ProcfsReader.parseStartTimeTicks("not a proc stat record"));
        assertThrows(IllegalArgumentException.class,
                () -> CgroupV2ProcfsReader.parseStartTimeTicks(statRecord("worker", -1)));
        assertThrows(IllegalArgumentException.class,
                () -> CgroupV2ProcfsReader.parseStartTimeTicks(statRecord("worker", "9223372036854775808")));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void readsCurrentProcessThroughSecureProcfsHandles() throws IOException {
        long pid = ProcessHandle.current().pid();
        CgroupV2ProcfsReader.ProcessSnapshot snapshot = new CgroupV2ProcfsReader().read(pid);

        assertEquals(pid, snapshot.pid());
        assertTrue(snapshot.startTimeTicks() > 0);
        assertFalse(snapshot.cgroup().isEmpty());
        assertFalse(snapshot.mountInfo().isEmpty());
    }

    @Test
    void rejectsNonPositivePidBeforeAccessingProcfs() {
        assertThrows(IllegalArgumentException.class, () -> new CgroupV2ProcfsReader().read(0));
        assertThrows(IllegalArgumentException.class, () -> new CgroupV2ProcfsReader().read(-1));
    }

    private static String statRecord(String command, long startTime) {
        return statRecord(command, Long.toString(startTime));
    }

    private static String statRecord(String command, String startTime) {
        StringBuilder fields = new StringBuilder("123 (").append(command).append(") S");
        // Fields 4 through 21 (18 values) precede field 22, starttime.
        for (int i = 0; i < 18; i++) fields.append(" 1");
        return fields.append(' ').append(startTime).append(" 0 0\n").toString();
    }
}
