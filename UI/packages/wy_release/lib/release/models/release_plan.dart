/// What a release would contain, from `POST /projects/{id}/release/plan`.
class ReleasePlan {
  const ReleasePlan({
    required this.target,
    required this.artifactId,
    required this.version,
    required this.processes,
    required this.components,
    required this.connectors,
    required this.usesAgents,
    required this.requiredSecrets,
    required this.requiredConfig,
    required this.files,
    required this.notes,
    required this.bundleSha256,
    this.dependencyGraph = const {},
    this.agentDelegation = const {},
  });

  final String target;
  final String artifactId;
  final String version;
  final List<String> processes;
  final List<String> components;
  final List<String> connectors;
  final bool usesAgents;
  final List<String> requiredSecrets;
  final List<String> requiredConfig;
  final List<String> files;
  final List<String> notes;
  final String bundleSha256;

  /// Auditable, schema-versioned project graph returned by the publisher.
  final Map<String, dynamic> dependencyGraph;

  /// Publisher-derived compatibility assessment for agent-to-agent calls.
  /// Empty when the released bundle contains no delegation calls.
  final Map<String, dynamic> agentDelegation;

  String get delegationStatus =>
      (agentDelegation['status'] ?? '').toString().toUpperCase();
  String get delegationTarget =>
      (agentDelegation['target'] ?? target).toString();
  String? get delegationEngine {
    final value = agentDelegation['engine'];
    return value is String && value.trim().isNotEmpty ? value : null;
  }
  String get delegationRuntimePath =>
      (agentDelegation['runtimePath'] ?? '').toString();
  String get delegationReason => (agentDelegation['reason'] ?? '').toString();
  String get delegationEvidence => (agentDelegation['evidence'] ?? '').toString();

  List<dynamic> get definitionReferences =>
      dependencyGraph['references'] is List
          ? dependencyGraph['references'] as List
          : const [];
  List<dynamic> get externalReferences =>
      dependencyGraph['externalReferences'] is List
          ? dependencyGraph['externalReferences'] as List
          : const [];
  List<dynamic> get componentEdges => dependencyGraph['edges'] is List
      ? dependencyGraph['edges'] as List
      : const [];
  List<dynamic> get graphDefinitions => dependencyGraph['definitions'] is List
      ? dependencyGraph['definitions'] as List
      : const [];

  static List<String> _strings(Object? o) =>
      o is List ? [for (final x in o) '$x'] : const [];

  factory ReleasePlan.fromJson(Map<String, dynamic> j) => ReleasePlan(
        target: '${j['target'] ?? ''}',
        artifactId: '${j['artifactId'] ?? ''}',
        version: '${j['version'] ?? ''}',
        processes: _strings(j['processes']),
        components: _strings(j['components']),
        connectors: _strings(j['connectors']),
        usesAgents: j['usesAgents'] == true,
        requiredSecrets: _strings(j['requiredSecrets']),
        requiredConfig: _strings(j['requiredConfig']),
        files: _strings(j['files']),
        notes: _strings(j['notes']),
        bundleSha256: '${j['bundleSha256'] ?? ''}',
        dependencyGraph: j['dependencyGraph'] is Map
            ? Map<String, dynamic>.from(j['dependencyGraph'] as Map)
            : const {},
        agentDelegation: j['agentDelegation'] is Map
            ? Map<String, dynamic>.from(j['agentDelegation'] as Map)
            : const {},
      );

  /// One line for the card.
  String get summary =>
      '${processes.length} process(es), ${components.length} component(s), ${connectors.isEmpty ? 'no connectors' : 'connectors: ${connectors.join(', ')}'}, '
      '${requiredSecrets.length} secret(s), ${requiredConfig.length} setting(s), ${definitionReferences.length} definition link(s)';

  String get zipName => '$artifactId-$version.zip';
}
