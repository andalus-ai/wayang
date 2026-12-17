package tech.kayys.wayang.generator.planner;

import tech.kayys.wayang.generator.spi.ProviderPlan;

import java.util.List;
import java.util.Objects;

/** Immutable, deterministic order for all resolved generation dependencies. */
public record GenerationPlan(List<ProviderPlan> providersInOrder,
                             List<ResolvedTemplatePack> templatePacksInOrder,
                             List<GenerationNode> dependencyOrder) {
    public GenerationPlan(List<ProviderPlan> providersInOrder) {
        this(providersInOrder, List.of(), providersInOrder.stream()
                .map(plan -> new GenerationNode(GenerationNode.Kind.PROVIDER, plan.provider().id())).toList());
    }

    public GenerationPlan {
        providersInOrder = List.copyOf(Objects.requireNonNull(providersInOrder, "providersInOrder"));
        templatePacksInOrder = List.copyOf(Objects.requireNonNull(templatePacksInOrder, "templatePacksInOrder"));
        dependencyOrder = List.copyOf(Objects.requireNonNull(dependencyOrder, "dependencyOrder"));
    }
}
