import 'provisioning_models.dart';

/// Boundary between Flutter UI and platform-specific privileged operations.
///
/// Desktop implementations may download verified artifacts and supervise
/// owned processes/containers. Web implementations should expose remote
/// connection only and must never emulate local process execution.
abstract interface class ProvisioningHost {
  Future<ProvisioningInspection> inspectEnvironment();

  /// Resolve and validate the plan against the current host and trusted
  /// release metadata. Implementations must reject unsupported profiles,
  /// incompatible versions, insufficient disk and unavailable prerequisites.
  Future<ProvisioningPlan> validatePlan(ProvisioningPlan plan);

  /// Execute a previously reviewed plan. Implementations must emit progress
  /// only after each operation has actually advanced.
  Stream<ProvisioningProgress> provision(ProvisioningPlan plan);

  Future<List<ComponentHealth>> getHealth();

  /// Stops only processes/containers created and owned by this host adapter.
  Future<void> stopOwnedServices();
}
