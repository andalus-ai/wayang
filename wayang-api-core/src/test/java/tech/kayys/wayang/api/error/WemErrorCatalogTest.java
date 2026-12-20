package tech.kayys.wayang.api.error;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WemErrorCatalogTest {

    @Test
    void exposesEveryRegisteredLegacyDefinition() {
        assertEquals(9, WemErrorCatalog.definitions().size());
        assertEquals(WemErrorCategory.VALIDATION,
                WemErrorCatalog.require(WemErrorCatalog.WYG_VALD_001).category());
        assertEquals(400, WemErrorCatalog.require(WemErrorCatalog.WYG_VALD_001).defaultHttpStatus());
        assertEquals("errors.legacy.badRequest",
                WemErrorCatalog.require(WemErrorCatalog.WYG_VALD_001).messageKey());
    }

    @Test
    void returnsEmptyForUnknownCodesAndRejectsRequiredLookup() {
        assertTrue(WemErrorCatalog.find("WYG-USER-999").isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> WemErrorCatalog.require("WYG-USER-999"));
        assertThrows(NullPointerException.class, () -> WemErrorCatalog.find(null));
    }

    @Test
    void keepsDefinitionsImmutable() {
        assertThrows(UnsupportedOperationException.class,
                () -> WemErrorCatalog.definitions().clear());
    }
}
