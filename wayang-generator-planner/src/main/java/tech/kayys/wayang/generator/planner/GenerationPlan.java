package tech.kayys.wayang.generator.planner;

import tech.kayys.wayang.generator.spi.ProviderPlan;

import java.util.List;
import java.util.Objects;

/** Immutable, deterministic provider execution order and the exact provider plans it covers. */
public record GenerationPlan(List<ProviderPlan> providersInOrder) {
    public GenerationPlan {
        providersInOrder = List.copyOf(Objects.requireNonNull(providersInOrder, "providersInOrder"));
    }
}
