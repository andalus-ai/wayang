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
  });

  final String id;
  final String title;
  final String description;
  final AgentBlueprintZone zone;
  final AgentBlueprintNodeKind kind;
}

enum AgentBlueprintZone {
  identity('Identity & behavior'),
  reasoning('Reasoning & model'),
  knowledge('Knowledge & memory'),
  actions('Actions'),
  skills('Skills'),
  trust('Trust & governance');

  const AgentBlueprintZone(this.label);
  final String label;
}

enum AgentBlueprintNodeKind { agent, model, tools, skills, guardrails, runtime }

List<AgentBlueprintNode> agentBlueprintNodes(Map<String, dynamic> document) {
  final nodes = <AgentBlueprintNode>[
    AgentBlueprintNode(
      id: 'agent',
      title: _text(document['name']) ?? _text(document['id']) ?? 'Agent',
      description: 'Agent identity and behavior',
      zone: AgentBlueprintZone.identity,
      kind: AgentBlueprintNodeKind.agent,
    ),
  ];

  final model = _text(document['model']);
  if (model != null) {
    nodes.add(AgentBlueprintNode(
      id: 'model',
      title: model,
      description: 'Configured model identifier',
      zone: AgentBlueprintZone.reasoning,
      kind: AgentBlueprintNodeKind.model,
    ));
  }

  final tools = document['tools'];
  if (tools is List && tools.isNotEmpty) {
    nodes.add(AgentBlueprintNode(
      id: 'tools',
      title: '${tools.length} tool reference${tools.length == 1 ? '' : 's'}',
      description: 'Configured agent tool references',
      zone: AgentBlueprintZone.actions,
      kind: AgentBlueprintNodeKind.tools,
    ));
  }

  final skills = document['skills'];
  if (skills is List && skills.isNotEmpty) {
    nodes.add(AgentBlueprintNode(
      id: 'skills',
      title: '${skills.length} skill reference${skills.length == 1 ? '' : 's'}',
      description: 'Published skill references',
      zone: AgentBlueprintZone.skills,
      kind: AgentBlueprintNodeKind.skills,
    ));
  }

  final options = document['options'];
  final guardrails = options is Map ? options['guardrails'] : null;
  if (guardrails is Map && guardrails.isNotEmpty) {
    nodes.add(const AgentBlueprintNode(
      id: 'guardrails',
      title: 'Output guardrails',
      description: 'Configured output restrictions',
      zone: AgentBlueprintZone.trust,
      kind: AgentBlueprintNodeKind.guardrails,
    ));
  }

  if (document['maxSteps'] != null || document['timeoutSeconds'] != null) {
    nodes.add(const AgentBlueprintNode(
      id: 'runtime',
      title: 'Execution limits',
      description: 'Optional runtime limits',
      zone: AgentBlueprintZone.trust,
      kind: AgentBlueprintNodeKind.runtime,
    ));
  }
  return List.unmodifiable(nodes);
}

String? _text(Object? value) {
  if (value is! String || value.trim().isEmpty) return null;
  return value.trim();
}
