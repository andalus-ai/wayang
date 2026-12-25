package tech.kayys.wayang.generator.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import tech.kayys.wayang.generator.spi.ArtifactInput;
import tech.kayys.wayang.generator.spi.ArtifactOutput;
import tech.kayys.wayang.generator.spi.PlannedOutput;
import tech.kayys.wayang.generator.spi.ProviderIdentity;
import tech.kayys.wayang.generator.spi.ProviderPlan;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

class ArtifactDependencyGraphTest {
    private final GenerationPlanner planner = new GenerationPlanner();

    @Test
    void ordersArtifactProducerBeforeConsumerEvenWhenIdsSortInOppositeOrder() {
        var consumer = descriptor("wayang.a-consumer", Set.of("wayang.z-producer"));
        var producer = descriptor("wayang.z-producer", Set.of());
        var producerPlan = plan("wayang.z-producer",
                List.of(), List.of(new ArtifactOutput("openapi", "api-contract", "contracts/openapi.yaml")));
        var consumerPlan = plan("wayang.a-consumer",
                List.of(new ArtifactInput("wayang.z-producer", "openapi", "api-contract")), List.of());

        var result = planner.plan(List.of(consumer, producer), List.of(consumerPlan, producerPlan),
                policies("wayang.a-consumer", "wayang.z-producer"));

        assertEquals(List.of("wayang.z-producer", "wayang.a-consumer"),
                result.providersInOrder().stream().map(p -> p.provider().id()).toList());
    }

    @Test
    void rejectsMissingArtifactProducerAndMissingArtifact() {
        var consumer = descriptor("wayang.consumer", Set.of());
        var missingProducer = plan("wayang.consumer",
                List.of(new ArtifactInput("wayang.missing", "schema", "json-schema")), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(consumer), List.of(missingProducer), policies("wayang.consumer")));

        var producer = descriptor("wayang.producer", Set.of());
        var consumerWithDependency = descriptor("wayang.consumer", Set.of("wayang.producer"));
        var missingArtifact = plan("wayang.consumer",
                List.of(new ArtifactInput("wayang.producer", "schema", "json-schema")), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(consumerWithDependency, producer),
                        List.of(missingArtifact, plan("wayang.producer", List.of(), List.of())),
                        policies("wayang.consumer", "wayang.producer")));
    }

    @Test
    void rejectsArtifactKindMismatchAndInvalidOutputBinding() {
        var producer = descriptor("wayang.producer", Set.of());
        var consumer = descriptor("wayang.consumer", Set.of("wayang.producer"));
        var wrongKind = plan("wayang.consumer",
                List.of(new ArtifactInput("wayang.producer", "schema", "yaml-document")), List.of());
        var producerPlan = plan("wayang.producer", List.of(),
                List.of(new ArtifactOutput("schema", "json-schema", "schema/provider.json")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(producer, consumer), List.of(producerPlan, wrongKind),
                        policies("wayang.producer", "wayang.consumer")));

        var unbackedOutput = new ProviderPlan(new ProviderIdentity("wayang.producer", "1.0.0"),
                "service", new byte[0], List.of(), List.of(),
                List.of(new ArtifactOutput("schema", "json-schema", "missing.json")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(producer), List.of(unbackedOutput), policies("wayang.producer")));
    }

    @Test
    void detectsCyclesAcrossProviderAndArtifactEdges() {
        var producer = descriptor("wayang.producer", Set.of("wayang.consumer"));
        var consumer = descriptor("wayang.consumer", Set.of("wayang.producer"));
        var producerPlan = plan("wayang.producer", List.of(),
                List.of(new ArtifactOutput("bundle", "source-bundle", "bundle/source.zip")));
        var consumerPlan = plan("wayang.consumer",
                List.of(new ArtifactInput("wayang.producer", "bundle", "source-bundle")), List.of());

        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(producer, consumer), List.of(producerPlan, consumerPlan),
                        policies("wayang.producer", "wayang.consumer")));
    }

    @Test
    void rejectsDuplicateArtifactIdsAndSelfConsumption() {
        var provider = descriptor("wayang.provider", Set.of());
        var duplicate = plan("wayang.provider", List.of(),
                List.of(new ArtifactOutput("schema", "json-schema", "one.json"),
                        new ArtifactOutput("schema", "json-schema", "two.json")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(duplicate), policies("wayang.provider")));

        var selfInput = plan("wayang.provider",
                List.of(new ArtifactInput("wayang.provider", "schema", "json-schema")), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(selfInput), policies("wayang.provider")));
    }

    private ProviderDescriptor descriptor(String id, Set<String> dependencies) {
        return new ProviderDescriptor(new ProviderIdentity(id, "1.0.0"), dependencies);
    }

    private ProviderPlan plan(String id, List<ArtifactInput> inputs, List<ArtifactOutput> outputs) {
        var fileOutputs = outputs.stream().map(output -> new PlannedOutput(output.relativePath(),
                output.artifactKind(), PlannedOutput.Ownership.GENERATED,
                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED)).toList();
        return new ProviderPlan(new ProviderIdentity(id, "1.0.0"), "service", new byte[0],
                fileOutputs, inputs, outputs);
    }

    private List<VerifiedProviderPolicy> policies(String... ids) {
        return java.util.Arrays.stream(ids).map(id -> new VerifiedProviderPolicy(
                new ProviderIdentity(id, "1.0.0"), Set.of("service"),
                Set.of("json-schema", "api-contract", "source-bundle"),
                List.of(new OutputDeclaration("**/*.json", "json-schema", PlannedOutput.Ownership.GENERATED,
                        PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED),
                        new OutputDeclaration("**/*.yaml", "api-contract", PlannedOutput.Ownership.GENERATED,
                                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED),
                        new OutputDeclaration("**/*.zip", "source-bundle", PlannedOutput.Ownership.GENERATED,
                                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED))))
                .toList();
    }
}
