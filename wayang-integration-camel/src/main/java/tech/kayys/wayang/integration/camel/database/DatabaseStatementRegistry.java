package tech.kayys.wayang.integration.camel.database;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable, administrator-owned allowlist of SQL statement definitions. */
public final class DatabaseStatementRegistry {
    private final Map<String, DatabaseStatementDefinition> statements;

    public DatabaseStatementRegistry(Collection<DatabaseStatementDefinition> definitions) {
        Objects.requireNonNull(definitions, "definitions");
        Map<String, DatabaseStatementDefinition> copy = new LinkedHashMap<>();
        for (DatabaseStatementDefinition definition : definitions) {
            Objects.requireNonNull(definition, "definition");
            if (copy.putIfAbsent(definition.statementId(), definition) != null) {
                throw new IllegalArgumentException("Duplicate database statement ID: " + definition.statementId());
            }
        }
        if (copy.isEmpty()) throw new IllegalArgumentException("At least one approved statement is required");
        this.statements = Map.copyOf(copy);
    }

    public DatabaseStatementDefinition require(String statementId) {
        DatabaseStatementDefinition definition = statements.get(statementId);
        if (definition == null) throw new SecurityException("Database statement ID is not registered");
        return definition;
    }

    public int size() { return statements.size(); }
}
