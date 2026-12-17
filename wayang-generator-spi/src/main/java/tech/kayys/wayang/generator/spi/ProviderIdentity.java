package tech.kayys.wayang.generator.spi;

import java.util.Objects;
import java.util.regex.Pattern;

/** Runtime identity that the host must match against the verified package manifest. */
public record ProviderIdentity(String id, String version) {
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+");
    private static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(-[0-9A-Za-z.-]+)?(\\+[0-9A-Za-z.-]+)?");

    public ProviderIdentity {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(version, "version");
        if (!ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Provider id must be a reverse-domain identifier");
        }
        if (!VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("Provider version must be SemVer");
        }
    }
}
