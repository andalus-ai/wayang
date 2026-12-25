package tech.kayys.wayang.generator.host.sandbox;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CgroupV2ResourceParserTest {
    private final CgroupV2ResourceParser parser = new CgroupV2ResourceParser();

    @Test
    void parsesFiniteCpuQuotaAsMilliCpusUsingConservativeRounding() {
        assertEquals(CgroupV2ResourceParser.Limit.finite(500),
                parser.parseCpuMax("50000 100000\n"));
        assertEquals(CgroupV2ResourceParser.Limit.finite(334),
                parser.parseCpuMax("33333 100000"));
        assertEquals(CgroupV2ResourceParser.Limit.finite(1),
                parser.parseCpuMax("1 100000"));
    }

    @Test
    void representsUnlimitedCpuWithoutInventingANumericCeiling() {
        assertEquals(CgroupV2ResourceParser.Limit.unlimitedLimit(),
                parser.parseCpuMax("max 100000"));
    }

    @Test
    void parsesFiniteAndUnlimitedMemoryAndPidLimits() {
        assertEquals(CgroupV2ResourceParser.Limit.finite(536870912),
                parser.parseMemoryMax("536870912\n"));
        assertEquals(CgroupV2ResourceParser.Limit.unlimitedLimit(),
                parser.parseMemoryMax("max\n"));
        assertEquals(CgroupV2ResourceParser.Limit.finite(64),
                parser.parsePidsMax("64\n"));
        assertEquals(CgroupV2ResourceParser.Limit.unlimitedLimit(),
                parser.parsePidsMax("max"));
    }

    @Test
    void rejectsMalformedCpuFieldsAndNonPositiveValues() {
        assertThrows(IllegalArgumentException.class, () -> parser.parseCpuMax("50000"));
        assertThrows(IllegalArgumentException.class, () -> parser.parseCpuMax("50000 100000 extra"));
        assertThrows(IllegalArgumentException.class, () -> parser.parseCpuMax("0 100000"));
        assertThrows(IllegalArgumentException.class, () -> parser.parseCpuMax("50000 0"));
        assertThrows(IllegalArgumentException.class, () -> parser.parseCpuMax("max 0"));
        assertThrows(IllegalArgumentException.class, () -> parser.parseCpuMax("50000 100000\t"));
    }

    @Test
    void rejectsMalformedScalarLimitsAndOverflow() {
        assertThrows(IllegalArgumentException.class, () -> parser.parseMemoryMax("0"));
        assertThrows(IllegalArgumentException.class, () -> parser.parseMemoryMax("-1"));
        assertThrows(IllegalArgumentException.class, () -> parser.parsePidsMax("1 2"));
        assertThrows(IllegalArgumentException.class,
                () -> parser.parsePidsMax("999999999999999999999999999999"));
        assertThrows(IllegalArgumentException.class,
                () -> parser.parseCpuMax("9223372036854775807 1"));
    }

    @Test
    void limitRejectsInvalidRepresentation() {
        assertThrows(IllegalArgumentException.class, () -> new CgroupV2ResourceParser.Limit(true, 1));
        assertThrows(IllegalArgumentException.class, () -> new CgroupV2ResourceParser.Limit(false, 0));
    }
}
