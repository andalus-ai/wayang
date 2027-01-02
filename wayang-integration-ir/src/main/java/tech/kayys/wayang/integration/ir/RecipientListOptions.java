package tech.kayys.wayang.integration.ir;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Engine-neutral Recipient List contract. Static destinations are endpoint IDs, never URIs.
 * Dynamic destinations are resolved from a named header and intersected with the deployment
 * allowlist before any dispatch.
 */
public record RecipientListOptions(
        List<String> staticEndpointIds,
        String dynamicHeader,
        Set<String> allowedEndpointIds,
        boolean parallelProcessing,
        boolean stopOnException,
        int maxRecipients,
        int maxConcurrency) {

    public RecipientListOptions {
        Objects.requireNonNull(staticEndpointIds, "staticEndpointIds");
        Objects.requireNonNull(allowedEndpointIds, "allowedEndpointIds");
        staticEndpointIds = List.copyOf(staticEndpointIds);
        allowedEndpointIds = Set.copyOf(allowedEndpointIds);
        if (staticEndpointIds.size() > 64 || allowedEndpointIds.size() > 256) {
            throw new IllegalArgumentException("Recipient lists are bounded to 64 static and 256 allowed endpoints");
        }
        if (staticEndpointIds.stream().anyMatch(id -> id == null || id.isBlank())
                || allowedEndpointIds.stream().anyMatch(id -> id == null || id.isBlank())) {
            throw new IllegalArgumentException("Endpoint IDs must be non-blank");
        }
        if (staticEndpointIds.stream().distinct().count() != staticEndpointIds.size()) {
            throw new IllegalArgumentException("Static recipient endpoint IDs must be unique");
        }
        if (dynamicHeader != null && (dynamicHeader.isBlank() || dynamicHeader.length() > 128)) {
            throw new IllegalArgumentException("dynamicHeader must be null or a non-blank name up to 128 characters");
        }
        if (staticEndpointIds.isEmpty() && dynamicHeader == null) {
            throw new IllegalArgumentException("At least one static endpoint or a dynamic header is required");
        }
        if (!allowedEndpointIds.containsAll(staticEndpointIds)) {
            throw new IllegalArgumentException("Every static recipient must be in allowedEndpointIds");
        }
        if (maxRecipients < 1 || maxRecipients > 64) {
            throw new IllegalArgumentException("maxRecipients must be between 1 and 64");
        }
        if (maxConcurrency < 1 || maxConcurrency > 64 || (!parallelProcessing && maxConcurrency != 1)) {
            throw new IllegalArgumentException("maxConcurrency must be 1..64 and equal 1 for sequential dispatch");
        }
        if (staticEndpointIds.size() > maxRecipients) {
            throw new IllegalArgumentException("Static recipient count exceeds maxRecipients");
        }
    }
}
