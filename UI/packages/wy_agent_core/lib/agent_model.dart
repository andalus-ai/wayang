import 'agent/agent_node.dart';
export 'agent/agent_node.dart';

List<AgentNode> AgentNodes(Map<String, dynamic> document) {
  final nodes = <AgentNode>[
    AgentNode(
      id: 'agent',
      title: _text(document['name']) ?? _text(document['id']) ?? 'Agent',
      description: 'Agent identity and behavior',
      zone: AgentZone.identity,
      kind: AgentNodeKind.agent,
      agentName: _text(document['name']) ?? '',
      agentPersona:
          document['options'] is Map &&
              (document['options'] as Map)['persona'] is Map
          ? _copyJsonMap((document['options'] as Map)['persona'] as Map)
          : const {},
      systemPrompt: document['systemPrompt'] is String
          ? document['systemPrompt'] as String
          : '',
      inputTemplate: document['inputTemplate'] is String
          ? document['inputTemplate'] as String
          : '',
    ),
  ];

  final model = document['model'] is String ? document['model'] as String : '';
  nodes.add(
    AgentNode(
      id: 'model',
      title: model.trim().isEmpty ? 'Choose a model' : model.trim(),
      description: model.trim().isEmpty
          ? 'No legacy model identifier is configured'
          : 'Legacy model identifier · provider is not inferred',
      zone: AgentZone.reasoning,
      kind: AgentNodeKind.model,
      modelIdentifier: model,
    ),
  );

  final tools = document['tools'];
  if (tools is List) {
    var toolIndex = 0;
    for (final raw in tools) {
      if (raw is! Map) continue;
      final name = _text(raw['name']) ?? 'Tool ${toolIndex + 1}';
      final type = _text(raw['type']);
      final description = _text(raw['description']);
      final approvalNames = document['requireApproval'];
      final approval =
          (approvalNames is List &&
              approvalNames.whereType<String>().contains(name)) ||
          raw['needsApproval'] == true;
      final config = raw['config'] is Map
          ? raw['config'] as Map
          : const <Object?, Object?>{};
      final delegationId = _text(config['agent']);
      final details = <String>[
        if (type == 'agent') 'Delegation',
        if (type != 'agent' && type != null) type,
        if (type == 'agent')
          delegationId == null
              ? 'Choose a saved agent'
              : 'Saved agent configured',
        if (description != null) description,
        if (approval) 'Human approval required',
      ];
      nodes.add(
        AgentNode(
          id: 'tool:$toolIndex:${_text(raw['name']) ?? 'unnamed'}',
          title: name,
          description: details.isEmpty
              ? 'Configured tool reference'
              : details.join(' · '),
          zone: AgentZone.actions,
          kind: AgentNodeKind.tool,
          sourceIndex: toolIndex++,
          toolType: type,
          toolDescription: description,
          needsApproval: approval,
          toolConfig: raw['config'] is Map
              ? _copyJsonMap(raw['config'] as Map)
              : const {},
        ),
      );
    }
  }

  final skills = document['skills'];
  if (skills is List) {
    var skillIndex = 0;
    for (final raw in skills) {
      final skill = _text(raw);
      if (skill == null) continue;
      nodes.add(
        AgentNode(
          id: 'skill:$skillIndex:$skill',
          title: skill,
          description: 'Published skill reference',
          zone: AgentZone.skills,
          kind: AgentNodeKind.skill,
          sourceIndex: skillIndex++,
        ),
      );
    }
  }

  final options = document['options'] is Map
      ? document['options'] as Map
      : const <Object?, Object?>{};
  final rawGuardrails = options['guardrails'];
  final guardrails = rawGuardrails is Map
      ? rawGuardrails
      : const <Object?, Object?>{};
  final redact = guardrails['redact'];
  final blockedTerms = guardrails['blockedTerms'];
  final maxOutputChars = guardrails['maxOutputChars'];
  final configuredGuardrails =
      maxOutputChars != null ||
      (redact is List && redact.isNotEmpty) ||
      (blockedTerms is List && blockedTerms.isNotEmpty);
  nodes.add(
    AgentNode(
      id: 'guardrails',
      title: 'Guardrails',
      description: configuredGuardrails
          ? 'Output protections configured'
          : 'No output protections configured',
      zone: AgentZone.trust,
      kind: AgentNodeKind.guardrails,
      guardrailMaxOutputChars: maxOutputChars,
      guardrailRedact: redact is List
          ? [
              for (final value in redact)
                if (value is String) value,
            ]
          : const [],
      guardrailBlockedTerms: blockedTerms is List
          ? [
              for (final value in blockedTerms)
                if (value is String) value,
            ]
          : const [],
    ),
  );

  nodes.add(
    AgentNode(
      id: 'runtime',
      title: 'Execution limits',
      description:
          document['maxSteps'] == null && document['timeoutSeconds'] == null
          ? 'Runtime defaults · no explicit limits'
          : 'Explicit execution limits configured',
      zone: AgentZone.trust,
      kind: AgentNodeKind.runtime,
      runtimeMaxSteps: document['maxSteps'],
      runtimeTimeoutSeconds: document['timeoutSeconds'],
    ),
  );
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
