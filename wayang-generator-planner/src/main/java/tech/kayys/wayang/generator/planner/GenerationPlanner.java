package tech.kayys.wayang.generator.planner;

import tech.kayys.wayang.generator.spi.ArtifactInput;
import tech.kayys.wayang.generator.spi.ArtifactOutput;
import tech.kayys.wayang.generator.spi.PlannedOutput;
import tech.kayys.wayang.generator.spi.ProviderPlan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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

    /** Backward-compatible provider-only planning entry point. */
    public GenerationPlan plan(Collection<ProviderDescriptor> descriptors,
                               Collection<ProviderPlan> providerPlans,
                               Collection<VerifiedProviderPolicy> verifiedPolicies) {
        return plan(descriptors, providerPlans, verifiedPolicies, List.of());
    }

    public GenerationPlan plan(Collection<ProviderDescriptor> descriptors,
                               Collection<ProviderPlan> providerPlans,
                               Collection<VerifiedProviderPolicy> verifiedPolicies,
                               Collection<ResolvedTemplatePack> resolvedTemplatePacks) {
        Objects.requireNonNull(descriptors, "descriptors");
        Objects.requireNonNull(providerPlans, "providerPlans");
        Objects.requireNonNull(verifiedPolicies, "verifiedPolicies");
        Objects.requireNonNull(resolvedTemplatePacks, "resolvedTemplatePacks");

        Map<String, ProviderDescriptor> byId = new HashMap<>();
        for (ProviderDescriptor descriptor : descriptors) {
            Objects.requireNonNull(descriptor, "descriptor");
            String id = descriptor.identity().id();
            if (byId.putIfAbsent(id, descriptor) != null) {
                throw new IllegalArgumentException("Multiple selected versions for provider: " + id);
            }
        }
        Map<String, ResolvedTemplatePack> packsById = indexTemplatePacks(resolvedTemplatePacks);
        if (byId.isEmpty() && packsById.isEmpty()) {
            if (!providerPlans.isEmpty() || !verifiedPolicies.isEmpty()) {
                throw new IllegalArgumentException("Plans or policies supplied without provider descriptors");
            }
            return new GenerationPlan(List.of(), List.of(), List.of());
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

        validateTemplatePackRequirements(byId, packsById);
        validateArtifactDeclarations(byId, plansById);
        List<GenerationNode> dependencyOrder = topologicalOrder(byId, plansById, packsById);
        List<String> orderedProviderIds = dependencyOrder.stream()
                .filter(node -> node.kind() == GenerationNode.Kind.PROVIDER)
                .map(GenerationNode::id).toList();
        validateSingleTarget(orderedProviderIds, plansById);
        validateOutputCollisions(orderedProviderIds, plansById);
        List<ProviderPlan> orderedPlans = orderedProviderIds.stream().map(plansById::get).toList();
        List<ResolvedTemplatePack> orderedPacks = dependencyOrder.stream()
                .filter(node -> node.kind() == GenerationNode.Kind.TEMPLATE_PACK)
                .map(node -> packsById.get(node.id())).toList();
        return new GenerationPlan(orderedPlans, orderedPacks, dependencyOrder);
    }

    private Map<String, ResolvedTemplatePack> indexTemplatePacks(Collection<ResolvedTemplatePack> packs) {
        Map<String, ResolvedTemplatePack> result = new HashMap<>();
        for (ResolvedTemplatePack pack : packs) {
            Objects.requireNonNull(pack, "resolvedTemplatePack");
            if (result.putIfAbsent(pack.id(), pack) != null) {
                throw new IllegalArgumentException("Multiple selected versions for template pack: " + pack.id());
            }
        }
        return result;
    }

    private void validateTemplatePackRequirements(Map<String, ProviderDescriptor> providers,
                                                  Map<String, ResolvedTemplatePack> packs) {
        for (String providerId : new TreeSet<>(providers.keySet())) {
            for (TemplatePackRequirement requirement : providers.get(providerId).templatePackRequirements()) {
                ResolvedTemplatePack selected = packs.get(requirement.id());
                if (selected == null) {
                    if (requirement.optional()) continue;
                    throw new IllegalArgumentException("Missing required template pack " + requirement.id()
                            + " for provider " + providerId);
                }
                if (!TemplatePackVersionRange.matches(requirement.versionRange(), selected.version())) {
                    throw new IllegalArgumentException("Resolved template pack " + requirement.id() + "@"
                            + selected.version() + " does not satisfy provider " + providerId
                            + " range " + requirement.versionRange());
                }
            }
        }
        Set<String> reachablePacks = new HashSet<>();
        for (ProviderDescriptor provider : providers.values()) {
            for (TemplatePackRequirement requirement : provider.templatePackRequirements()) {
                if (packs.containsKey(requirement.id())) {
                    collectTemplatePackDependencies(requirement.id(), packs, reachablePacks);
                }
            }
        }
        Set<String> unusedPacks = new TreeSet<>(packs.keySet());
        unusedPacks.removeAll(reachablePacks);
        if (!unusedPacks.isEmpty()) {
            throw new IllegalArgumentException("Resolved template packs are not required by any selected provider: "
                    + unusedPacks);
        }
        for (String packId : new TreeSet<>(packs.keySet())) {
            ResolvedTemplatePack pack = packs.get(packId);
            for (TemplatePackRequirement requirement : pack.dependencies()) {
                ResolvedTemplatePack selected = packs.get(requirement.id());
                if (selected == null) {
                    if (requirement.optional()) continue;
                    throw new IllegalArgumentException("Missing template-pack dependency " + requirement.id()
                            + " required by " + packId);
                }
                if (!TemplatePackVersionRange.matches(requirement.versionRange(), selected.version())) {
                    throw new IllegalArgumentException("Resolved template-pack dependency " + requirement.id()
                            + "@" + selected.version() + " does not satisfy " + packId
                            + " range " + requirement.versionRange());
                }
            }
        }
    }

    private void collectTemplatePackDependencies(String packId, Map<String, ResolvedTemplatePack> packs,
                                                 Set<String> reachable) {
        if (!reachable.add(packId)) return;
        ResolvedTemplatePack pack = packs.get(packId);
        for (TemplatePackRequirement requirement : pack.dependencies()) {
            if (packs.containsKey(requirement.id())) {
                collectTemplatePackDependencies(requirement.id(), packs, reachable);
            }
        }
    }

    private void validateArtifactDeclarations(Map<String, ProviderDescriptor> descriptors,
                                               Map<String, ProviderPlan> plans) {
        Map<String, Map<String, ArtifactOutput>> produced = new HashMap<>();
        for (String providerId : new TreeSet<>(plans.keySet())) {
            ProviderPlan plan = plans.get(providerId);
            Map<String, ArtifactOutput> artifacts = new HashMap<>();
            Set<String> outputPaths = new HashSet<>();
            for (PlannedOutput output : plan.outputs()) outputPaths.add(output.relativePath());
            for (ArtifactOutput artifact : plan.artifactOutputs()) {
                if (artifacts.putIfAbsent(artifact.artifactId(), artifact) != null) {
                    throw new IllegalArgumentException("Duplicate artifact output ID from " + providerId
                            + ": " + artifact.artifactId());
                }
                if (!outputPaths.contains(artifact.relativePath())) {
                    throw new IllegalArgumentException("Artifact " + artifact.artifactId() + " from " + providerId
                            + " references an undeclared planned output path: " + artifact.relativePath());
                }
                PlannedOutput backing = plan.outputs().stream()
                        .filter(output -> output.relativePath().equals(artifact.relativePath()))
                        .findFirst().orElseThrow();
                if (!backing.artifactKind().equals(artifact.artifactKind())) {
                    throw new IllegalArgumentException("Artifact kind differs from its planned file output for "
                            + providerId + ":" + artifact.artifactId());
                }
            }
            produced.put(providerId, Map.copyOf(artifacts));
        }

        for (String consumerId : new TreeSet<>(plans.keySet())) {
            Set<String> seen = new HashSet<>();
            for (ArtifactInput input : plans.get(consumerId).artifactInputs()) {
                String key = input.producerProviderId() + ":" + input.artifactId();
                if (!seen.add(key)) {
                    throw new IllegalArgumentException("Duplicate artifact input for " + consumerId + ": " + key);
                }
                if (consumerId.equals(input.producerProviderId())) {
                    throw new IllegalArgumentException("Provider cannot consume its own planned artifact: "
                            + consumerId + ":" + input.artifactId());
                }
                if (!descriptors.containsKey(input.producerProviderId())) {
                    throw new IllegalArgumentException("Missing artifact producer " + input.producerProviderId()
                            + " required by " + consumerId);
                }
                if (!descriptors.get(consumerId).requiredProviderIds().contains(input.producerProviderId())) {
                    throw new IllegalArgumentException("Artifact producer " + input.producerProviderId()
                            + " is not declared as a provider dependency of " + consumerId);
                }
                ArtifactOutput output = produced.getOrDefault(input.producerProviderId(), Map.of())
                        .get(input.artifactId());
                if (output == null) {
                    throw new IllegalArgumentException("Missing artifact " + input.artifactId() + " from producer "
                            + input.producerProviderId() + " required by " + consumerId);
                }
                if (!output.artifactKind().equals(input.artifactKind())) {
                    throw new IllegalArgumentException("Artifact kind mismatch for " + consumerId + " input "
                            + key + ": expected " + input.artifactKind() + " but producer declares "
                            + output.artifactKind());
                }
            }
        }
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

    private Map<String, VerifiedProviderPolicy> indexPolicies(Collection<VerifiedProviderPolicy> verifiedPolicies) {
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
                            .matches(planned.relativePath())).toList();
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

    private List<GenerationNode> topologicalOrder(Map<String, ProviderDescriptor> providers,
                                                  Map<String, ProviderPlan> plans,
                                                  Map<String, ResolvedTemplatePack> packs) {
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, Set<String>> dependents = new HashMap<>();
        providers.keySet().forEach(id -> addNode(new GenerationNode(GenerationNode.Kind.PROVIDER, id),
                indegree, dependents));
        packs.keySet().forEach(id -> addNode(new GenerationNode(GenerationNode.Kind.TEMPLATE_PACK, id),
                indegree, dependents));

        for (ProviderDescriptor descriptor : providers.values()) {
            String dependent = nodeKey(GenerationNode.Kind.PROVIDER, descriptor.identity().id());
            for (String dependency : descriptor.requiredProviderIds()) {
                addEdge(nodeKey(GenerationNode.Kind.PROVIDER, dependency), dependent, indegree, dependents);
            }
            for (TemplatePackRequirement requirement : descriptor.templatePackRequirements()) {
                if (packs.containsKey(requirement.id())) {
                    addEdge(nodeKey(GenerationNode.Kind.TEMPLATE_PACK, requirement.id()), dependent, indegree, dependents);
                }
            }
        }
        for (ResolvedTemplatePack pack : packs.values()) {
            String dependent = nodeKey(GenerationNode.Kind.TEMPLATE_PACK, pack.id());
            for (TemplatePackRequirement requirement : pack.dependencies()) {
                if (packs.containsKey(requirement.id())) {
                    addEdge(nodeKey(GenerationNode.Kind.TEMPLATE_PACK, requirement.id()), dependent,
                            indegree, dependents);
                }
            }
        }
        for (String consumerId : new TreeSet<>(plans.keySet())) {
            for (ArtifactInput input : plans.get(consumerId).artifactInputs()) {
                addEdge(nodeKey(GenerationNode.Kind.PROVIDER, input.producerProviderId()),
                        nodeKey(GenerationNode.Kind.PROVIDER, consumerId), indegree, dependents);
            }
        }

        PriorityQueue<String> ready = new PriorityQueue<>(ID_ORDER);
        indegree.forEach((id, count) -> { if (count == 0) ready.add(id); });
        List<GenerationNode> ordered = new ArrayList<>(indegree.size());
        while (!ready.isEmpty()) {
            String key = ready.remove();
            ordered.add(parseNode(key));
            for (String dependent : dependents.get(key)) {
                int remaining = indegree.compute(dependent, (ignored, count) -> count - 1);
                if (remaining == 0) ready.add(dependent);
            }
        }
        if (ordered.size() != indegree.size()) {
            Set<String> cyclic = new TreeSet<>(indegree.keySet());
            Set<String> resolved = new HashSet<>();
            ordered.forEach(node -> resolved.add(nodeKey(node.kind(), node.id())));
            cyclic.removeAll(resolved);
            throw new IllegalArgumentException("Combined provider/template-pack/artifact dependency cycle: "
                    + cyclic);
        }
        return List.copyOf(ordered);
    }

    private void addNode(GenerationNode node, Map<String, Integer> indegree,
                         Map<String, Set<String>> dependents) {
        String key = nodeKey(node.kind(), node.id());
        indegree.put(key, 0);
        dependents.put(key, new TreeSet<>(ID_ORDER));
    }

    private String nodeKey(GenerationNode.Kind kind, String id) {
        return (kind == GenerationNode.Kind.PROVIDER ? "provider:" : "template:") + id;
    }

    private GenerationNode parseNode(String key) {
        if (key.startsWith("provider:")) {
            return new GenerationNode(GenerationNode.Kind.PROVIDER, key.substring("provider:".length()));
        }
        return new GenerationNode(GenerationNode.Kind.TEMPLATE_PACK, key.substring("template:".length()));
    }

    private void addEdge(String prerequisite, String dependent, Map<String, Integer> indegree,
                         Map<String, Set<String>> dependents) {
        if (dependents.get(prerequisite).add(dependent)) {
            indegree.compute(dependent, (ignored, count) -> count + 1);
        }
    }

    private void validateSingleTarget(List<String> orderedIds, Map<String, ProviderPlan> plansById) {
        if (orderedIds.isEmpty()) return;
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
