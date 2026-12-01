enum StudioContributionKind { editor, documentSchema, validator, palette, inspector, preview, template, connectorCatalog, compilerAdapter, runtimeComponent, engineAdapter }
enum StudioDependencyScope { authoring, runtime }

class StudioCapabilityDependency {
  const StudioCapabilityDependency({required this.id, required this.versionConstraint, required this.scope, this.optional = false});
  final String id;
  final String versionConstraint;
  final StudioDependencyScope scope;
  final bool optional;
}

class StudioCapabilityContribution {
  const StudioCapabilityContribution({required this.id, required this.kind, required this.version, this.documentKind});
  final String id;
  final StudioContributionKind kind;
  final String version;
  final String? documentKind;
}

/// Declarative Studio realm metadata; it does not install code or verify runtime availability.
class StudioCapabilityManifest {
  const StudioCapabilityManifest({required this.id, required this.version, required this.name, required this.description, required this.contributions, this.dependencies = const [], this.engineIds = const []});
  final String id;
  final String version;
  final String name;
  final String description;
  final List<StudioCapabilityContribution> contributions;
  final List<StudioCapabilityDependency> dependencies;
  final List<String> engineIds;
  Iterable<StudioCapabilityDependency> get authoringDependencies => dependencies.where((d) => d.scope == StudioDependencyScope.authoring);
  Iterable<StudioCapabilityDependency> get runtimeDependencies => dependencies.where((d) => d.scope == StudioDependencyScope.runtime);
}

List<String> validateStudioCapabilityManifests(List<StudioCapabilityManifest> manifests) {
  final errors = <String>[];
  final ids = <String>{};
  for (final manifest in manifests) {
    if (manifest.id.trim().isEmpty || manifest.id != manifest.id.toLowerCase()) errors.add('Capability ID must be non-empty lowercase: "${manifest.id}".');
    if (!ids.add(manifest.id)) errors.add('Duplicate Studio capability ID "${manifest.id}".');
    if (manifest.version.trim().isEmpty) errors.add('Capability "${manifest.id}" must declare a version.');
    final contributionIds = <String>{};
    for (final contribution in manifest.contributions) {
      if (contribution.id.trim().isEmpty) {
        errors.add('Capability "${manifest.id}" has a contribution with an empty ID.');
      } else if (!contributionIds.add(contribution.id)) {
        errors.add('Capability "${manifest.id}" has duplicate contribution "${contribution.id}".');
      }
    }
    final dependencyIds = <String>{};
    for (final dependency in manifest.dependencies) {
      if (dependency.id.trim().isEmpty || dependency.versionConstraint.trim().isEmpty) {
        errors.add('Capability "${manifest.id}" has an incomplete dependency declaration.');
      } else if (!dependencyIds.add('${dependency.scope.name}:${dependency.id}')) {
        errors.add('Capability "${manifest.id}" has duplicate ${dependency.scope.name} dependency "${dependency.id}".');
      }
    }
  }
  return List.unmodifiable(errors);
}
