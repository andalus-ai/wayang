package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.regex.Pattern;

/** Opaque provider/key locator for credentials; never a credential value or connection string. */
public record KafkaCredentialReference(String providerId, String key) {
    private static final Pattern PROVIDER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,511}");

    public KafkaCredentialReference {
        Objects.requireNonNull(providerId, "providerId");
        if (!PROVIDER.matcher(providerId).matches()) {
            throw new IllegalArgumentException("providerId has an invalid format");
        }
        Objects.requireNonNull(key, "key");
        if (!KEY.matcher(key).matches() || key.contains("//") || key.endsWith("/")) {
            throw new IllegalArgumentException("credential key has an invalid format");
        }
    }
}
