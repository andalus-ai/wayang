import 'package:wy_plugin_core/plugins/capability_manifest.dart';

/// Trusted server definition-type descriptor returned by
/// `GET /api/v1/catalog/definition-types`.
class DefinitionTypeContract {
  const DefinitionTypeContract({
    required this.apiVersion,
    required this.kind,
    required this.schema,
    required this.studioEngineIds,
    this.legacyKind,
  });

  final String apiVersion;
  final String kind;
  final String? legacyKind;
  final Map<String, dynamic> schema;
  final List<String> studioEngineIds;

  factory DefinitionTypeContract.fromJson(Map<String, dynamic> json) {
    final apiVersion = json['apiVersion'];
    final kind = json['kind'];
    final legacyKind = json['legacyKind'];
    final schema = json['schema'];
    final engines = json['studioEngineIds'];
    if (apiVersion is! String || kind is! String ||
        (legacyKind != null && legacyKind is! String) ||
        schema is! Map || engines is! List ||
        engines.any((value) => value is! String)) {
      throw const FormatException('Malformed trusted definition-type descriptor');
    }
    return DefinitionTypeContract(
      apiVersion: apiVersion,
      kind: kind,
      legacyKind: legacyKind as String?,
      schema: schema.map((key, value) => MapEntry('$key', value)),
      studioEngineIds: engines.cast<String>().toList(growable: false),
    );
  }
}

/// Compares the installed Studio authoring inventory with trusted server
/// contracts. It deliberately does not infer aliases or register new types.
List<String> validateDefinitionTypeContracts({
  required List<StudioCapabilityManifest> manifests,
  required List<DefinitionTypeContract> serverTypes,
}) {
  final errors = <String>[];
  final byApiVersion = <String, DefinitionTypeContract>{};
  for (final type in serverTypes) {
    if (byApiVersion.containsKey(type.apiVersion)) {
      errors.add('Server catalog contains duplicate apiVersion "${type.apiVersion}".');
    } else {
      byApiVersion[type.apiVersion] = type;
    }
  }

  for (final manifest in manifests) {
    final documentKinds = manifest.contributions
        .map((contribution) => contribution.documentKind)
        .whereType<String>()
        .toSet()
        .toList()
      ..sort();
    for (final apiVersion in documentKinds) {
      final descriptor = byApiVersion[apiVersion];
      if (descriptor == null) {
        errors.add(
          'Studio capability "${manifest.id}" declares unsupported document type "$apiVersion".',
        );
        continue;
      }
      final declaredEngines = manifest.engineIds.toSet();
      final trustedEngines = descriptor.studioEngineIds.toSet();
      if (declaredEngines.length != trustedEngines.length ||
          !declaredEngines.containsAll(trustedEngines)) {
        errors.add(
          'Studio capability "${manifest.id}" engine IDs for "$apiVersion" '
          'do not match the server contract (Studio: ${_sorted(declaredEngines)}; '
          'server: ${_sorted(trustedEngines)}).',
        );
      }
    }
  }
  return List.unmodifiable(errors);
}

List<String> _sorted(Set<String> values) => values.toList()..sort();
