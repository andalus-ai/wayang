import 'provisioning_models.dart';

/// Resolves a user's choices into a deterministic, dependency-ordered plan.
///
/// This is deliberately metadata-only: it never downloads, executes or starts
/// software. The host adapter must validate artifact provenance and obtain
/// consent before performing privileged operations.
class ProvisioningPlanResolver {
  const ProvisioningPlanResolver();

  ProvisioningPlan resolve(ProvisioningSelection selection) {
    if (selection.profile == DeploymentProfile.existingEnvironment) {
      return ProvisioningPlan(
        profile: selection.profile,
        components: const [],
        requiresRemoteEndpoint: true,
      );
    }

    final requirements = <String, ComponentRequirement>{};

    void add(ComponentRequirement requirement) {
      final previous = requirements[requirement.id];
      if (previous != null) {
        if (previous.kind != requirement.kind) {
          throw StateError(
            'Component id "${requirement.id}" maps to conflicting kinds.',
          );
        }
        requirements[requirement.id] = ComponentRequirement(
          id: previous.id,
          kind: previous.kind,
          required: previous.required || requirement.required,
          dependencies: {...previous.dependencies, ...requirement.dependencies},
        );
      } else {
        requirements[requirement.id] = requirement;
      }
    }

    add(const ComponentRequirement(
      id: 'wayang-api',
      kind: ComponentKind.wayangApi,
      required: true,
    ));

    // The gateway is a separate process/container and fronts the Wayang API.
    add(const ComponentRequirement(
      id: 'iket-gateway',
      kind: ComponentKind.iketGateway,
      required: true,
      dependencies: {'wayang-api'},
    ));

    if (selection.capabilities.contains(WorkspaceCapability.agentBuilder)) {
      add(const ComponentRequirement(
        id: 'andalus-agent-runtime',
        kind: ComponentKind.andalusAgentRuntime,
        required: true,
        dependencies: {'wayang-api'},
      ));
    }

    if (selection.durableWorkflowExecution) {
      add(const ComponentRequirement(
        id: 'gamelan-workflow-runtime',
        kind: ComponentKind.gamelanWorkflowRuntime,
        required: true,
        dependencies: {'wayang-api'},
      ));
    }

    if (selection.capabilities.contains(WorkspaceCapability.integration)) {
      // Camel is an execution capability selected into the Wayang runtime,
      // not an independently managed server process.
      add(const ComponentRequirement(
        id: 'camel-integration-runtime',
        kind: ComponentKind.camelIntegrationRuntime,
        required: true,
        dependencies: {'wayang-api'},
      ));
    }

    return ProvisioningPlan(
      profile: selection.profile,
      components: _topologicalOrder(requirements),
      requiresRemoteEndpoint: false,
    );
  }

  List<PlannedComponent> _topologicalOrder(
    Map<String, ComponentRequirement> requirements,
  ) {
    for (final requirement in requirements.values) {
      for (final dependency in requirement.dependencies) {
        if (!requirements.containsKey(dependency)) {
          throw StateError(
            'Component "${requirement.id}" depends on missing component "$dependency".',
          );
        }
      }
    }

    final visited = <String>{};
    final visiting = <String>{};
    final ordered = <PlannedComponent>[];

    void visit(String id) {
      if (visited.contains(id)) return;
      if (!visiting.add(id)) {
        throw StateError('Provisioning dependency cycle detected at "$id".');
      }

      final requirement = requirements[id]!;
      final dependencies = requirement.dependencies.toList()..sort();
      for (final dependency in dependencies) {
        visit(dependency);
      }

      visiting.remove(id);
      visited.add(id);
      ordered.add(PlannedComponent(
        id: requirement.id,
        kind: requirement.kind,
        required: requirement.required,
        dependencies: List.unmodifiable(dependencies),
      ));
    }

    final ids = requirements.keys.toList()..sort();
    for (final id in ids) {
      visit(id);
    }
    return List.unmodifiable(ordered);
  }
}
