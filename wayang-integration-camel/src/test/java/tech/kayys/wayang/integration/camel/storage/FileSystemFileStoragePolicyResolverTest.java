package tech.kayys.wayang.integration.camel.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.kayys.wayang.integration.ir.FileEndpointConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FileSystemFileStoragePolicyResolverTest {
    @TempDir Path temporary;

    @Test
    void resolvesOnlyTenantScopedPoliciesAndEnforcesOperatorLimits() throws Exception {
        Path tenantRoot = Files.createDirectory(temporary.resolve("tenant-a"));
        var resolver = new FileSystemFileStoragePolicyResolver(List.of(
                new FileSystemFileStoragePolicyResolver.StoragePolicy(
                        "tenant-a", "orders", tenantRoot, 128, 5, true, false)));
        ConfinedFileStore store = new ConfinedFileStore(resolver);
        var read = new FileEndpointConfiguration("orders", "",
                FileEndpointConfiguration.Operation.READ, "*.csv", 256, 5, false);
        assertThrows(IOException.class, () -> store.list("tenant-a", read));
        assertThrows(IOException.class, () -> store.list("tenant-b", read));
    }

    @Test
    void refusesSymbolicLinkComponentsInConfiguredStorageRoots() throws Exception {
        Path realRoot = Files.createDirectory(temporary.resolve("real-root"));
        Path linkedRoot = temporary.resolve("linked-root");
        Files.createSymbolicLink(linkedRoot, realRoot);
        var resolver = new FileSystemFileStoragePolicyResolver(List.of(
                new FileSystemFileStoragePolicyResolver.StoragePolicy(
                        "tenant-a", "linked", linkedRoot, 128, 5, true, true)));
        ConfinedFileStore store = new ConfinedFileStore(resolver);
        var read = new FileEndpointConfiguration("linked", "",
                FileEndpointConfiguration.Operation.READ, "*.csv", 128, 5, false);
        assertThrows(IOException.class, () -> store.list("tenant-a", read));
    }

    @Test
    void rejectsDuplicateTenantPolicyIdsAndPoliciesWithoutOperations() throws Exception {
        Path root = Files.createDirectory(temporary.resolve("root"));
        var policy = new FileSystemFileStoragePolicyResolver.StoragePolicy(
                "tenant-a", "shared", root, 128, 5, true, true);
        assertThrows(IllegalArgumentException.class,
                () -> new FileSystemFileStoragePolicyResolver(List.of(policy, policy)));
        assertThrows(IllegalArgumentException.class,
                () -> new FileSystemFileStoragePolicyResolver.StoragePolicy(
                        "tenant-a", "disabled", root, 128, 5, false, false));
    }
}
