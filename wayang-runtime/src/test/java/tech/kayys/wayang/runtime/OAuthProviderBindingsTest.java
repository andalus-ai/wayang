package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class OAuthProviderBindingsTest {

    @Test
    void mapsOnlyConnectorsThatUseGoogleOAuthConnections() {
        assertEquals("google", OAuthProviderBindings.providerFor("gmail").orElseThrow());
        assertEquals("google", OAuthProviderBindings.providerFor("gcal").orElseThrow());
        assertEquals("google", OAuthProviderBindings.providerFor("gsheets").orElseThrow());
        assertTrue(OAuthProviderBindings.providerFor("github").isEmpty());
        assertTrue(OAuthProviderBindings.providerFor("http").isEmpty());
    }

    @Test
    void mappingIsImmutableAndDoesNotNormalizeUnknownNamesIntoKnownConnectors() {
        assertThrows(UnsupportedOperationException.class,
                () -> OAuthProviderBindings.all().put("slack", "google"));
        assertTrue(OAuthProviderBindings.providerFor("GMAIL").isEmpty());
    }
}
