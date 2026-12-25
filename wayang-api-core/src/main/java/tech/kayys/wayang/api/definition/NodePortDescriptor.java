package tech.kayys.wayang.api.definition;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Versioned graph data/control port contract. This is authoring metadata; it
 * does not define how a domain engine schedules or executes a node.
 */
public record NodePortDescriptor(
        String id,
        Direction direction,
        String schemaRef,
        boolean required,
        boolean nullable,
        MissingInputPolicy missingInputPolicy,
        Cardinality cardinality,
        int maxConnections,
        boolean streaming) {

    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9.-]{0,62}");
    private static final Pattern SCHEMA_REF = Pattern.compile("[a-z][a-z0-9.-]*/[a-z0-9][a-zA-Z0-9._/-]{0,127}");

    public NodePortDescriptor {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Port id must be a stable lowercase identifier");
        }
        Objects.requireNonNull(direction, "direction");
        if (schemaRef == null || !SCHEMA_REF.matcher(schemaRef).matches()) {
            throw new IllegalArgumentException("schemaRef must be a namespaced schema identifier");
        }
        Objects.requireNonNull(missingInputPolicy, "missingInputPolicy");
        Objects.requireNonNull(cardinality, "cardinality");
        if (maxConnections < 0) {
            throw new IllegalArgumentException("maxConnections must not be negative");
        }
        if (direction == Direction.OUTPUT && required) {
            throw new IllegalArgumentException("Output ports cannot declare required input presence");
        }
        if (!required && missingInputPolicy == MissingInputPolicy.BLOCKING) {
            throw new IllegalArgumentException("An optional port cannot have a blocking missing-input policy");
        }
    }

    public enum Direction { INPUT, OUTPUT }

    /** ADVISORY reports an unconnected/null required input without blocking authoring. */
    public enum MissingInputPolicy { ADVISORY, BLOCKING }

    public enum Cardinality { SINGLE, MANY }
}
