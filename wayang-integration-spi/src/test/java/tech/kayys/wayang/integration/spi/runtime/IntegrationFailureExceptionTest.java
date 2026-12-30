package tech.kayys.wayang.integration.spi.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IntegrationFailureExceptionTest {

    @Test
    void preservesTransientDispositionAndCause() {
        IllegalStateException cause = new IllegalStateException("temporary dependency failure");

        IntegrationFailureException failure = IntegrationFailureException.transientFailure(
                "dependency unavailable", cause);

        assertEquals(IntegrationFailureException.Disposition.TRANSIENT, failure.disposition());
        assertEquals(cause, failure.getCause());
    }

    @Test
    void preservesPermanentDispositionAndCause() {
        IllegalArgumentException cause = new IllegalArgumentException("invalid request");

        IntegrationFailureException failure = IntegrationFailureException.permanentFailure(
                "request rejected", cause);

        assertEquals(IntegrationFailureException.Disposition.PERMANENT, failure.disposition());
        assertEquals(cause, failure.getCause());
    }

    @Test
    void allowsMissingCause() {
        IntegrationFailureException failure = new IntegrationFailureException(
                "permanent validation failure", IntegrationFailureException.Disposition.PERMANENT);

        assertNull(failure.getCause());
        assertEquals(IntegrationFailureException.Disposition.PERMANENT, failure.disposition());
    }

    @Test
    void rejectsMissingDisposition() {
        assertThrows(NullPointerException.class,
                () -> new IntegrationFailureException("unclassified", null));
    }
}
