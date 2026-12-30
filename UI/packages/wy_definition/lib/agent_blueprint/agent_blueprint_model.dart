enum AgentBlueprintNodeStatus { configured, needsConfiguration, optional }

/// Read-only projection of supported agent definition fields for Agent Blueprint.
///
/// The projection deliberately does not invent edges or interpret unknown JSON.
class AgentBlueprintNode {
  const AgentBlueprintNode({
    required this.id,
    required this.title,
    required this.description,
    required this.zone,
    required this.kind,
    this.sourceIndex,
    this.toolType,
    this.toolDescription,
    this.needsApproval = false,
    this.toolConfig = const {},
    this.agentName = '',
    this.agentPersona = const {},
    this.systemPrompt = '',
    this.inputTemplate = '',
    this.modelIdentifier = '',
    this.runtimeMaxSteps,
    this.runtimeTimeoutSeconds,
    this.guardrailMaxOutputChars,
    this.guardrailRedact = const [],
    this.guardrailBlockedTerms = const [],
  });

  final String id;
  final String title;
  final String description;
  final AgentBlueprintZone zone;
  final AgentBlueprintNodeKind kind;
  final int? sourceIndex;
  final String? toolType;
  final String? toolDescription;
  final bool needsApproval;
  final Map<String, dynamic> toolConfig;
  final String agentName;
  final Map<String, dynamic> agentPersona;
  final String systemPrompt;
  final String inputTemplate;
  final String modelIdentifier;
  final Object? runtimeMaxSteps;
  final Object? runtimeTimeoutSeconds;
  final Object? guardrailMaxOutputChars;
  final List<String> guardrailRedact;
  final List<String> guardrailBlockedTerms;

  /// True when this tool uses the canonical saved-agent connector contract.
  bool get isDelegation =>
      kind == AgentBlueprintNodeKind.tool && toolType == 'agent';

  /// The opaque saved-agent ID configured for a delegation tool, if present.
  String? get delegationAgentId {
    if (!isDelegation) return null;
    final value = toolConfig['agent'];
    return value is String && value.trim().isNotEmpty ? value.trim() : null;
  }

  /// A conservative authoring hint, not a server validation result.
  AgentBlueprintNodeStatus get status => switch (kind) {
        AgentBlueprintNodeKind.agent => agentName.trim().isEmpty
            ? AgentBlueprintNodeStatus.needsConfiguration
            : AgentBlueprintNodeStatus.configured,
        AgentBlueprintNodeKind.model => modelIdentifier.trim().isEmpty
            ? AgentBlueprintNodeStatus.needsConfiguration
            : AgentBlueprintNodeStatus.configured,
        AgentBlueprintNodeKind.tool => toolType == null ||
                toolType!.trim().isEmpty ||
                (isDelegation && delegationAgentId == null)
            ? AgentBlueprintNodeStatus.needsConfiguration
            : AgentBlueprintNodeStatus.configured,
        AgentBlueprintNodeKind.skill => AgentBlueprintNodeStatus.configured,
        AgentBlueprintNodeKind.runtime => AgentBlueprintNodeStatus.optional,
        AgentBlueprintNodeKind.guardrails => guardrailMaxOutputChars == null &&
                guardrailRedact.isEmpty && guardrailBlockedTerms.isEmpty
            ? AgentBlueprintNodeStatus.optional
            : AgentBlueprintNodeStatus.configured,
      };

  String get statusLabel => switch (status) {
        AgentBlueprintNodeStatus.configured => 'Configured',
        AgentBlueprintNodeStatus.needsConfiguration => 'Needs setup',
        AgentBlueprintNodeStatus.optional => 'Optional',
      };
}

enum AgentBlueprintZone {
  identity('Identity & behavior'),
  reasoning('Reasoning & model'),
  knowledge('Knowledge & memory'),
  actions('Actions'),
  skills('Skills'),
  trust('Trust & limits');

  const AgentBlueprintZone(this.label);
  final String label;
}

enum AgentBlueprintNodeKind { agent, model, tool, skill, runtime, guardrails }

List<AgentBlueprintNode> agentBlueprintNodes(Map<String, dynamic> document) {
  final nodes = <AgentBlueprintNode>[
    AgentBlueprintNode(
      id: 'agent',
      title: _text(document['name']) ?? _text(document['id']) ?? 'Agent',
      description: 'Agent identity and behavior',
      zone: AgentBlueprintZone.identity,
      kind: AgentBlueprintNodeKind.agent,
      agentName: _text(document['name']) ?? '',
      agentPersona: document['options'] is Map && (document['options'] as Map)['persona'] is Map
          ? _copyJsonMap((document['options'] as Map)['persona'] as Map)
          : const {},
      systemPrompt: document['systemPrompt'] is String ? document['systemPrompt'] as String : '',
      inputTemplate: document['inputTemplate'] is String ? document['inputTemplate'] as String : '',
    ),
  ];

  final model = document['model'] is String ? document['model'] as String : '';
  nodes.add(AgentBlueprintNode(
    id: 'model',
    title: model.trim().isEmpty ? 'Choose a model' : model.trim(),
    description: model.trim().isEmpty
        ? 'No legacy model identifier is configured'
        : 'Legacy model identifier · provider is not inferred',
    zone: AgentBlueprintZone.reasoning,
    kind: AgentBlueprintNodeKind.model,
    modelIdentifier: model,
  ));

  final tools = document['tools'];
  if (tools is List) {
    var toolIndex = 0;
    for (final raw in tools) {
      if (raw is! Map) continue;
      final name = _text(raw['name']) ?? 'Tool ${toolIndex + 1}';
      final type = _text(raw['type']);
      final description = _text(raw['description']);
      final approvalNames = document['requireApproval'];
      final approval = (approvalNames is List &&
              approvalNames.whereType<String>().contains(name)) ||
          raw['needsApproval'] == true;
      final config = raw['config'] is Map ? raw['config'] as Map : const <Object?, Object?>{};
      final delegationId = _text(config['agent']);
      final details = <String>[
        if (type == 'agent') 'Delegation',
        if (type != 'agent' && type != null) type,
        if (type == 'agent')
          delegationId == null ? 'Choose a saved agent' : 'Saved agent configured',
        if (description != null) description,
        if (approval) 'Human approval required',
      ];
      nodes.add(AgentBlueprintNode(
        id: 'tool:$toolIndex:${_text(raw['name']) ?? 'unnamed'}',
        title: name,
        description: details.isEmpty ? 'Configured tool reference' : details.join(' · '),
        zone: AgentBlueprintZone.actions,
        kind: AgentBlueprintNodeKind.tool,
        sourceIndex: toolIndex++,
        toolType: type,
        toolDescription: description,
        needsApproval: approval,
        toolConfig: raw['config'] is Map
            ? _copyJsonMap(raw['config'] as Map)
            : const {},
      ));
    }
  }

  final skills = document['skills'];
  if (skills is List) {
    var skillIndex = 0;
    for (final raw in skills) {
      final skill = _text(raw);
      if (skill == null) continue;
      nodes.add(AgentBlueprintNode(
        id: 'skill:$skillIndex:$skill',
        title: skill,
        description: 'Published skill reference',
        zone: AgentBlueprintZone.skills,
        kind: AgentBlueprintNodeKind.skill,
        sourceIndex: skillIndex++,
      ));
    }
  }

  final options = document['options'] is Map
      ? document['options'] as Map
      : const <Object?, Object?>{};
  final rawGuardrails = options['guardrails'];
  final guardrails = rawGuardrails is Map ? rawGuardrails : const <Object?, Object?>{};
  final redact = guardrails['redact'];
  final blockedTerms = guardrails['blockedTerms'];
  final maxOutputChars = guardrails['maxOutputChars'];
  final configuredGuardrails = maxOutputChars != null ||
      (redact is List && redact.isNotEmpty) ||
      (blockedTerms is List && blockedTerms.isNotEmpty);
  nodes.add(AgentBlueprintNode(
    id: 'guardrails',
    title: 'Guardrails',
    description: configuredGuardrails
        ? 'Output protections configured'
        : 'No output protections configured',
    zone: AgentBlueprintZone.trust,
    kind: AgentBlueprintNodeKind.guardrails,
    guardrailMaxOutputChars: maxOutputChars,
    guardrailRedact: redact is List
        ? [for (final value in redact) if (value is String) value]
        : const [],
    guardrailBlockedTerms: blockedTerms is List
        ? [for (final value in blockedTerms) if (value is String) value]
        : const [],
  ));

  nodes.add(AgentBlueprintNode(
    id: 'runtime',
    title: 'Execution limits',
    description: document['maxSteps'] == null && document['timeoutSeconds'] == null
        ? 'Runtime defaults · no explicit limits'
        : 'Explicit execution limits configured',
    zone: AgentBlueprintZone.trust,
    kind: AgentBlueprintNodeKind.runtime,
    runtimeMaxSteps: document['maxSteps'],
    runtimeTimeoutSeconds: document['timeoutSeconds'],
  ));
  return List.unmodifiable(nodes);
}

String? _text(Object? value) {
  if (value is! String || value.trim().isEmpty) return null;
  return value.trim();
}

Map<String, dynamic> _copyJsonMap(Map value) => {
  for (final entry in value.entries)
    entry.key.toString(): _copyJsonValue(entry.value),
};

Object? _copyJsonValue(Object? value) {
  if (value is Map) return _copyJsonMap(value);
  if (value is List) return value.map(_copyJsonValue).toList();
  return value;
}
