enum AgentNodeStatus { configured, needsConfiguration, optional }

enum AgentZone {
  identity('Identity & behavior'),
  reasoning('Reasoning & model'),
  knowledge('Knowledge & memory'),
  actions('Actions'),
  skills('Skills'),
  trust('Trust & limits');

  const AgentZone(this.label);
  final String label;
}

enum AgentNodeKind { agent, model, tool, skill, runtime, guardrails }

/// Read-only projection of supported agent definition fields for Agent Blueprint.
///
/// The projection deliberately does not invent edges or interpret unknown JSON.
class AgentNode {
  const AgentNode({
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
  final AgentZone zone;
  final AgentNodeKind kind;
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
  bool get isDelegation => kind == AgentNodeKind.tool && toolType == 'agent';

  /// The opaque saved-agent ID configured for a delegation tool, if present.
  String? get delegationAgentId {
    if (!isDelegation) return null;
    final value = toolConfig['agent'];
    return value is String && value.trim().isNotEmpty ? value.trim() : null;
  }

  /// A conservative authoring hint, not a server validation result.
  AgentNodeStatus get status => switch (kind) {
    AgentNodeKind.agent =>
      agentName.trim().isEmpty
          ? AgentNodeStatus.needsConfiguration
          : AgentNodeStatus.configured,
    AgentNodeKind.model =>
      modelIdentifier.trim().isEmpty
          ? AgentNodeStatus.needsConfiguration
          : AgentNodeStatus.configured,
    AgentNodeKind.tool =>
      toolType == null ||
              toolType!.trim().isEmpty ||
              (isDelegation && delegationAgentId == null)
          ? AgentNodeStatus.needsConfiguration
          : AgentNodeStatus.configured,
    AgentNodeKind.skill => AgentNodeStatus.configured,
    AgentNodeKind.runtime => AgentNodeStatus.optional,
    AgentNodeKind.guardrails =>
      guardrailMaxOutputChars == null &&
              guardrailRedact.isEmpty &&
              guardrailBlockedTerms.isEmpty
          ? AgentNodeStatus.optional
          : AgentNodeStatus.configured,
  };

  String get statusLabel => switch (status) {
    AgentNodeStatus.configured => 'Configured',
    AgentNodeStatus.needsConfiguration => 'Needs setup',
    AgentNodeStatus.optional => 'Optional',
  };
}
