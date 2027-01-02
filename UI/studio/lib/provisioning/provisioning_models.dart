/// Stable, serializable vocabulary shared by the onboarding UI and host adapter.
enum DeploymentProfile {
  localStandalone,
  dockerCompose,
  existingEnvironment,
}

enum WorkspaceCapability {
  agentBuilder,
  integration,
  processAndDecisions,
  analytics,
}

enum ProvisioningState {
  notInspected,
  inspectionRequired,
  planReady,
  awaitingConsent,
  downloading,
  verifying,
  configuring,
  starting,
  waitingReady,
  ready,
  degraded,
  failed,
  stopping,
}

enum ComponentKind {
  wayangApi,
  iketGateway,
  andalusAgentRuntime,
  gamelanWorkflowRuntime,
  camelIntegrationRuntime,
}

class ComponentRequirement {
  const ComponentRequirement({
    required this.id,
    required this.kind,
    required this.required,
    this.dependencies = const {},
  });

  final String id;
  final ComponentKind kind;
  final bool required;
  final Set<String> dependencies;
}

class ProvisioningSelection {
  ProvisioningSelection({
    required this.profile,
    required Set<WorkspaceCapability> capabilities,
    this.durableWorkflowExecution = false,
  }) : capabilities = Set.unmodifiable(capabilities);

  final DeploymentProfile profile;
  final Set<WorkspaceCapability> capabilities;

  /// Gamelan is needed only when the user explicitly requests durable execution.
  final bool durableWorkflowExecution;
}

class PlannedComponent {
  const PlannedComponent({
    required this.id,
    required this.kind,
    required this.required,
    required this.dependencies,
  });

  final String id;
  final ComponentKind kind;
  final bool required;
  final List<String> dependencies;
}

class ProvisioningPlan {
  ProvisioningPlan({
    required this.profile,
    required List<PlannedComponent> components,
    required this.requiresRemoteEndpoint,
  }) : components = List.unmodifiable(components);

  final DeploymentProfile profile;
  final List<PlannedComponent> components;
  final bool requiresRemoteEndpoint;

  Iterable<PlannedComponent> get requiredComponents =>
      components.where((component) => component.required);
}

class ProvisioningInspection {
  const ProvisioningInspection({
    required this.supportedProfiles,
    required this.installedComponents,
    required this.availableDiskBytes,
    required this.containerRuntimeAvailable,
    required this.platformId,
  });

  final Set<DeploymentProfile> supportedProfiles;
  final Map<String, String> installedComponents;
  final int? availableDiskBytes;
  final bool containerRuntimeAvailable;
  final String platformId;
}

class ProvisioningProgress {
  const ProvisioningProgress({
    required this.componentId,
    required this.state,
    this.message,
    this.completedBytes,
    this.totalBytes,
  });

  final String componentId;
  final ProvisioningState state;
  final String? message;
  final int? completedBytes;
  final int? totalBytes;
}

class ComponentHealth {
  const ComponentHealth({
    required this.componentId,
    required this.state,
    required this.required,
    this.version,
    this.diagnostic,
  });

  final String componentId;
  final ProvisioningState state;
  final bool required;
  final String? version;
  final String? diagnostic;

  bool get isReady => state == ProvisioningState.ready;
}
