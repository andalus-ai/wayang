package tech.kayys.wayang.runtime;

import java.util.Map;
import java.util.Optional;

/**
 * Explicit mapping from OAuth-backed connector types to the provider that owns their consented scopes.
 *
 * <p>This registry identifies the credential provider only. The operation descriptor remains the
 * source of required scopes, and a matching connection is still not an invocation authorization grant.
 */
public final class OAuthProviderBindings {
    private static final Map<String, String> PROVIDERS_BY_CONNECTOR = Map.of(
            "gmail", "google",
            "gcal", "google",
            "gsheets", "google");

    private OAuthProviderBindings() {
    }

    public static Optional<String> providerFor(String connectorType) {
        if (connectorType == null || connectorType.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(PROVIDERS_BY_CONNECTOR.get(connectorType.trim()));
    }

    public static Map<String, String> all() {
        return PROVIDERS_BY_CONNECTOR;
    }
}
