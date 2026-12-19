package tech.kayys.wayang.api.error;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.api.ApiException;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WemErrorModelTest {

    @Test
    void acceptsCanonicalCodeAndRejectsMalformedCode() {
        assertEquals("WYG-WFLO-001", new WemErrorCode("WYG-WFLO-001").value());
        assertThrows(IllegalArgumentException.class, () -> new WemErrorCode("WYG-workflow-1"));
        assertThrows(IllegalArgumentException.class, () -> new WemErrorCode("WYG-WFLO-01"));
    }

    @Test
    void validatesAndCopiesBoundedFieldErrors() {
        var field = new WemFieldError("nodes[0].name",
                new WemErrorCode("WYG-NODE-001"), "errors.node.name.required");
        var source = new java.util.ArrayList<>(List.of(field));
        var error = new WemError(new WemErrorCode("WYG-WFLO-001"),
                WemErrorCategory.VALIDATION, WemErrorSeverity.WARNING, false,
                "errors.workflow.invalid", Instant.parse("2026-12-19T00:00:00Z"),
                "trace-1", "request-1", source);
        source.clear();
        assertEquals(1, error.fieldErrors().size());
        assertThrows(IllegalArgumentException.class,
                () -> new WemFieldError("bad\nfield", field.code(), "errors.field"));
        assertThrows(IllegalArgumentException.class, () -> new WemError(
                error.code(), error.category(), error.severity(), false, error.messageKey(),
                error.timestamp(), null, null,
                java.util.Collections.nCopies(WemError.MAX_FIELD_ERRORS + 1, field)));
    }

    @Test
    void adaptsEveryLegacyCodeWithoutForwardingUntrustedDetails() {
        var timestamp = Instant.parse("2026-12-19T00:00:00Z");
        for (ApiException.Code legacyCode : ApiException.Code.values()) {
            var legacy = new ApiException(legacyCode, "untrusted public text",
                    List.of("secret-token", "internal-host"));
            var wem = LegacyApiExceptionAdapter.toWem(legacy, timestamp, "trace", "correlation");
            assertTrue(wem.code().value().matches("WYG-[A-Z]{3,8}-[0-9]{3,6}"));
            assertEquals(timestamp, wem.timestamp());
            assertEquals("trace", wem.traceId());
            assertEquals("correlation", wem.correlationId());
            assertTrue(wem.fieldErrors().isEmpty());
            assertFalse(wem.messageKey().contains("secret"));
        }
    }

    @Test
    void preservesRetryMetadataAsAdvisoryMappingRatherThanHttpStatus() {
        var unavailable = LegacyApiExceptionAdapter.toWem(
                new ApiException(ApiException.Code.UNAVAILABLE, "offline"));
        var conflict = LegacyApiExceptionAdapter.toWem(
                new ApiException(ApiException.Code.CONFLICT, "conflict"));
        assertTrue(unavailable.retryable());
        assertFalse(conflict.retryable());
        assertEquals(WemErrorCategory.INFRASTRUCTURE, unavailable.category());
        assertEquals(WemErrorCategory.CONFLICT, conflict.category());
    }
}
