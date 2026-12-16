package tech.kayys.wayang.generator.planner;

import tech.kayys.wayang.generator.spi.PlannedOutput;
import tech.kayys.wayang.generator.spi.ProviderPlan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pure deterministic planner. Inputs must come from a trusted host that has verified package
 * provenance and manifest validity. This class performs no I/O or package trust decisions.
 */
public final class GenerationPlanner {
    private static final Comparator<String> ID_ORDER = Comparator.naturalOrder();

    public GenerationPlan plan(Collection<ProviderDescriptor> descriptors,
                               Collection<ProviderPlan> providerPlans,
                               Collection<VerifiedProviderPolicy> verifiedPolicies) {
        Objects.requireNonNull(descriptors, "descriptors");
        Objects.requireNonNull(providerPlans, "providerPlans");
        Objects.requireNonNull(verifiedPolicies, "verifiedPolicies");

        Map<String, ProviderDescriptor> byId = new HashMap<>();
        for (ProviderDescriptor descriptor : descriptors) {
            Objects.requireNonNull(descriptor, "descriptor");
            String id = descriptor.identity().id();
            if (byId.putIfAbsent(id, descriptor) != null) {
                throw new IllegalArgumentException("Multiple selected versions for provider: " + id);
            }
        }
        if (byId.isEmpty()) {
            if (!providerPlans.isEmpty() || !verifiedPolicies.isEmpty()) {
                throw new IllegalArgumentException("Plans or policies supplied without provider descriptors");
            }
            return new GenerationPlan(List.of());
        }

        Map<String, ProviderPlan> plansById = indexPlans(providerPlans);
        Map<String, VerifiedProviderPolicy> policiesById = indexPolicies(verifiedPolicies);
        if (!plansById.keySet().equals(byId.keySet())) {
            Set<String> missingPlans = new TreeSet<>(byId.keySet());
            missingPlans.removeAll(plansById.keySet());
            Set<String> unknownPlans = new TreeSet<>(plansById.keySet());
            unknownPlans.removeAll(byId.keySet());
            throw new IllegalArgumentException("Provider plan set mismatch; missing=" + missingPlans
                    + ", unknown=" + unknownPlans);
        }
        if (!policiesById.keySet().equals(byId.keySet())) {
            Set<String> missingPolicies = new TreeSet<>(byId.keySet());
            missingPolicies.removeAll(policiesById.keySet());
            Set<String> unknownPolicies = new TreeSet<>(policiesById.keySet());
            unknownPolicies.removeAll(byId.keySet());
            throw new IllegalArgumentException("Verified provider policy set mismatch; missing=" + missingPolicies
                    + ", unknown=" + unknownPolicies);
        }

        for (String providerId : new TreeSet<>(byId.keySet())) {
            ProviderDescriptor descriptor = byId.get(providerId);
            ProviderPlan providerPlan = plansById.get(providerId);
            VerifiedProviderPolicy policy = policiesById.get(providerId);
            if (!descriptor.identity().equals(providerPlan.provider())) {
                throw new IllegalArgumentException("Provider plan identity does not match resolved descriptor: "
                        + providerId);
            }
            if (!descriptor.identity().equals(policy.identity())) {
                throw new IllegalArgumentException("Verified manifest identity does not match resolved descriptor: "
                        + providerId);
            }
            if (!policy.deploymentTargets().contains(providerPlan.targetId())) {
                throw new IllegalArgumentException("Provider " + providerId
                        + " does not declare support for target " + providerPlan.targetId());
            }
            validateDeclaredOutputs(providerId, providerPlan, policy);
            for (String dependency : descriptor.requiredProviderIds()) {
                if (!byId.containsKey(dependency)) {
                    throw new IllegalArgumentException("Missing required provider " + dependency
                            + " for " + providerId);
                }
            }
        }

        List<String> orderedIds = topologicalOrder(byId);
        validateSingleTarget(orderedIds, plansById);
        validateOutputCollisions(orderedIds, plansById);
        List<ProviderPlan> orderedPlans = orderedIds.stream().map(plansById::get).toList();
        return new GenerationPlan(orderedPlans);
    }

    private Map<String, ProviderPlan> indexPlans(Collection<ProviderPlan> providerPlans) {
        Map<String, ProviderPlan> result = new HashMap<>();
        for (ProviderPlan providerPlan : providerPlans) {
            Objects.requireNonNull(providerPlan, "providerPlan");
            String id = providerPlan.provider().id();
            if (result.putIfAbsent(id, providerPlan) != null) {
                throw new IllegalArgumentException("Duplicate provider plan: " + id);
            }
        }
        return result;
    }

    private Map<String, VerifiedProviderPolicy> indexPolicies(
            Collection<VerifiedProviderPolicy> verifiedPolicies) {
        Map<String, VerifiedProviderPolicy> result = new HashMap<>();
        for (VerifiedProviderPolicy policy : verifiedPolicies) {
            Objects.requireNonNull(policy, "verifiedPolicy");
            String id = policy.identity().id();
            if (result.putIfAbsent(id, policy) != null) {
                throw new IllegalArgumentException("Duplicate verified provider policy: " + id);
            }
        }
        return result;
    }

    private void validateDeclaredOutputs(String providerId, ProviderPlan providerPlan,
                                         VerifiedProviderPolicy policy) {
        for (PlannedOutput planned : providerPlan.outputs()) {
            List<OutputDeclaration> matches = policy.outputs().stream()
                    .filter(declaration -> GlobPattern.compile(declaration.pathPattern())
                            .matches(planned.relativePath()))
                    .toList();
            if (matches.isEmpty()) {
                throw new IllegalArgumentException("Undeclared output path from " + providerId + ": "
                        + planned.relativePath());
            }
            if (matches.size() != 1) {
                throw new IllegalArgumentException("Ambiguous manifest output declarations for " + providerId
                        + ": " + planned.relativePath());
            }
            OutputDeclaration declaration = matches.get(0);
            if (!declaration.artifactKind().equals(planned.artifactKind())
                    || declaration.ownership() != planned.ownership()
                    || declaration.reconciliation() != planned.reconciliation()) {
                throw new IllegalArgumentException("Planned output metadata differs from manifest declaration for "
                        + providerId + ": " + planned.relativePath());
            }
        }
    }

    private List<String> topologicalOrder(Map<String, ProviderDescriptor> providers) {
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, Set<String>> dependents = new HashMap<>();
        providers.keySet().forEach(id -> {
            indegree.put(id, 0);
            dependents.put(id, new TreeSet<>(ID_ORDER));
        });

        for (ProviderDescriptor descriptor : providers.values()) {
            for (String dependency : descriptor.requiredProviderIds()) {
                indegree.compute(descriptor.identity().id(), (ignored, count) -> count + 1);
                dependents.get(dependency).add(descriptor.identity().id());
            }
        }

        PriorityQueue<String> ready = new PriorityQueue<>(ID_ORDER);
        indegree.forEach((id, count) -> {
            if (count == 0) {
                ready.add(id);
            }
        });

        List<String> ordered = new ArrayList<>(providers.size());
        while (!ready.isEmpty()) {
            String id = ready.remove();
            ordered.add(id);
            for (String dependent : dependents.get(id)) {
                int remaining = indegree.compute(dependent, (ignored, count) -> count - 1);
                if (remaining == 0) {
                    ready.add(dependent);
                }
            }
        }
        if (ordered.size() != providers.size()) {
            Set<String> cyclic = new TreeSet<>(providers.keySet());
            cyclic.removeAll(ordered);
            throw new IllegalArgumentException("Provider dependency cycle detected among: " + cyclic);
        }
        return List.copyOf(ordered);
    }

    private void validateSingleTarget(List<String> orderedIds, Map<String, ProviderPlan> plansById) {
        String selectedTarget = plansById.get(orderedIds.get(0)).targetId();
        for (String providerId : orderedIds) {
            String target = plansById.get(providerId).targetId();
            if (!selectedTarget.equals(target)) {
                throw new IllegalArgumentException("Provider plans target different deployment targets: "
                        + selectedTarget + " and " + target);
            }
        }
    }

    private void validateOutputCollisions(List<String> orderedIds, Map<String, ProviderPlan> plansById) {
        Map<String, OutputOwner> owners = new HashMap<>();
        for (String providerId : orderedIds) {
            for (PlannedOutput output : plansById.get(providerId).outputs()) {
                String portablePath = output.relativePath().toLowerCase(Locale.ROOT);
                OutputOwner previous = owners.putIfAbsent(portablePath, new OutputOwner(providerId, output));
                if (previous != null) {
                    throw new IllegalArgumentException("Output path collision (case-insensitive): "
                            + previous.output().relativePath() + " from " + previous.providerId()
                            + " conflicts with " + output.relativePath() + " from " + providerId);
                }
            }
        }
    }

    private record OutputOwner(String providerId, PlannedOutput output) { }
}
