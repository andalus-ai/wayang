package tech.kayys.wayang.integration.ir;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FileDatabaseEndpointConfigurationTest {
    @Test void fileConfigurationRejectsAbsoluteAndParentTraversalPaths() {
        assertThrows(IllegalArgumentException.class, () -> new FileEndpointConfiguration(
                "storage-main", "../secrets", FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false));
        assertThrows(IllegalArgumentException.class, () -> new FileEndpointConfiguration(
                "storage-main", "/etc", FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false));
        assertThrows(IllegalArgumentException.class, () -> new FileEndpointConfiguration(
                "storage-main", "incoming//nested", FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false));
        assertThrows(IllegalArgumentException.class, () -> new FileEndpointConfiguration(
                "storage-main", "incoming/./nested", FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10, false));
    }

    @Test void fileConfigurationBoundsFileAndPollResources() {
        assertThrows(IllegalArgumentException.class, () -> new FileEndpointConfiguration(
                "storage-main", "incoming", FileEndpointConfiguration.Operation.READ, "*.csv", 0, 10, false));
        assertThrows(IllegalArgumentException.class, () -> new FileEndpointConfiguration(
                "storage-main", "incoming", FileEndpointConfiguration.Operation.READ, "*.csv", 1024, 10001, false));
        assertThrows(IllegalArgumentException.class, () -> new FileEndpointConfiguration(
                "storage-main", "incoming", FileEndpointConfiguration.Operation.WRITE, "*.csv", 1024, 10, true));
    }

    @Test void databaseConfigurationAcceptsOnlyLogicalStatementReferences() {
        assertThrows(IllegalArgumentException.class, () -> new DatabaseEndpointConfiguration(
                "postgres-main", "select * from users", DatabaseEndpointConfiguration.Operation.SELECT, 100, 1000, 30));
        assertThrows(IllegalArgumentException.class, () -> new DatabaseEndpointConfiguration(
                "postgres-main", "orders.by-id", DatabaseEndpointConfiguration.Operation.SELECT, 100, 1000, 301));
        assertDoesNotThrow(() -> new DatabaseEndpointConfiguration(
                "postgres-main", "orders.by-id", DatabaseEndpointConfiguration.Operation.SELECT, 100, 1000, 30));
    }

    @Test void schemaV5CanonicalJsonIncludesTypedEndpointContracts() {
        var file = new FileEndpointConfiguration("storage-main", "inbound",
                FileEndpointConfiguration.Operation.READ, "*.json", 1_048_576, 25, true);
        var database = new DatabaseEndpointConfiguration("postgres-main", "orders.insert",
                DatabaseEndpointConfiguration.Operation.EXECUTE, 100, 500, 20);
        var endpoints = java.util.List.of(
                new EndpointDefinition("files", "file", EndpointRole.CONSUMER, Map.of(), Map.of(),
                        null, null, file, null),
                new EndpointDefinition("db", "database", EndpointRole.PRODUCER, Map.of(), Map.of(),
                        null, null, null, database));
        var definition = new IntegrationDefinition(5, "integration", "1.0.0", endpoints, java.util.List.of(), java.util.List.of());
        String json = CanonicalIntegrationJson.serialize(definition);
        assertTrue(json.contains("\"fileConfiguration\""));
        assertTrue(json.contains("\"databaseConfiguration\""));
        assertTrue(json.contains("\"statementId\":\"orders.insert\""));
    }

    @Test void validatorEnforcesOperationRoleAndComponentPairing() {
        var file = new FileEndpointConfiguration("storage-main", "inbound",
                FileEndpointConfiguration.Operation.READ, "*.json", 1024, 10, false);
        var endpoint = new EndpointDefinition("files", "file", EndpointRole.PRODUCER, Map.of(), Map.of(),
                null, null, file, null);
        var definition = new IntegrationDefinition(5, "integration", "1.0.0",
                java.util.List.of(endpoint), java.util.List.of(), java.util.List.of());
        var validator = new IntegrationDefinitionValidator(new StaticComponentCatalog(
                Set.of("file", "database"), Set.of()));
        assertTrue(validator.validate(definition).errors().stream()
                .anyMatch(issue -> issue.code().equals("WIR_FILE_ROLE_OPERATION")));
    }
}
