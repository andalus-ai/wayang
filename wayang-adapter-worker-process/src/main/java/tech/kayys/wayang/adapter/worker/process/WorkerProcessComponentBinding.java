package tech.kayys.wayang.adapter.worker.process;

import java.util.List;
import java.util.Collections;
import java.util.TreeSet;
import java.util.Objects;
import java.util.Set;

import tech.kayys.wayang.worker.process.protocol.WorkerProcessExpectation;

/**
 * Operator-owned binding between one resolved Wayang component and one exact worker implementation.
 * Input and context allowlists are intentionally empty by default.
 */
public record WorkerProcessComponentBinding(
        String componentId,
        String componentVersion,
        String hostId,
        String workerId,
        String capabilityId,
        String capabilityVersion,
        String implementationId,
        List<String> requiredFeatures,
        Set<String> allowedInputNames,
        Set<String> allowedContextAttributes) {

    public WorkerProcessComponentBinding {
        componentId = requireText(componentId, "componentId");
        componentVersion = requireText(componentVersion, "componentVersion");
        hostId = requireText(hostId, "hostId");
        workerId = requireText(workerId, "workerId");
        capabilityId = requireText(capabilityId, "capabilityId");
        capabilityVersion = requireText(capabilityVersion, "capabilityVersion");
        implementationId = requireText(implementationId, "implementationId");
        requiredFeatures = List.copyOf(Objects.requireNonNull(requiredFeatures, "requiredFeatures"));
        requiredFeatures.forEach(value -> requireText(value, "requiredFeature"));
        allowedInputNames = Collections.unmodifiableSet(
                new TreeSet<>(Objects.requireNonNull(allowedInputNames, "allowedInputNames")));
        allowedContextAttributes = Collections.unmodifiableSet(
                new TreeSet<>(Objects.requireNonNull(allowedContextAttributes, "allowedContextAttributes")));
        allowedInputNames.forEach(value -> requireText(value, "allowedInputName"));
        allowedContextAttributes.forEach(value -> requireText(value, "allowedContextAttribute"));
        if (allowedInputNames.size() > 128 || allowedContextAttributes.size() > 32) {
            throw new IllegalArgumentException("Worker projection allowlists exceed protocol limits");
        }
    }

    public WorkerProcessExpectation expectation() {
        return new WorkerProcessExpectation(hostId, workerId, capabilityId,
                capabilityVersion, implementationId, requiredFeatures);
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > 256) {
            throw new IllegalArgumentException(name + " must be non-blank and at most 256 characters");
        }
        return value;
    }
}
