import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_model.dart';

void main() {
  test('projects only known configured agent fields into blueprint blocks', () {
    final nodes = agentBlueprintNodes({
      'id': 'support',
      'name': 'Support assistant',
      'model': 'provider/model',
      'options': {
        'persona': {
          'role': 'Support agent',
          'tone': 'Calm',
          'language': 'English',
          'boundaries': ['Do not guess'],
          'customPersonaKey': true,
        },
        'customOption': 'preserve',
      },
      'systemPrompt': '  Use verified evidence.  ',
      'inputTemplate': '{{ input }}',
      'tools': [
        {'name': 'lookup', 'type': 'http', 'description': 'Find an order', 'needsApproval': true, 'config': {'knowledge': 'support', 'retrieval': {'method': 'hybrid', 'topK': 8}}},
        {'name': 'notify', 'type': 'mcp'},
      ],
      'skills': ['refund-policy', 'tone'],
      'maxSteps': 12,
      'timeoutSeconds': 180,
      'unknownFutureField': {'keep': true},
    });

    expect(nodes.map((node) => node.id), [
      'agent', 'model', 'tool:0:lookup', 'tool:1:notify',
      'skill:0:refund-policy', 'skill:1:tone', 'guardrails', 'runtime',
    ]);
    expect(nodes.first.title, 'Support assistant');
    expect(nodes.first.zone, AgentBlueprintZone.identity);
    expect(nodes.first.agentName, 'Support assistant');
    expect(nodes.first.agentPersona, {
      'role': 'Support agent',
      'tone': 'Calm',
      'language': 'English',
      'boundaries': ['Do not guess'],
      'customPersonaKey': true,
    });
    expect(nodes.first.systemPrompt, '  Use verified evidence.  ');
    expect(nodes.first.inputTemplate, '{{ input }}');
    expect(nodes[1].modelIdentifier, 'provider/model');
    expect(nodes[6].guardrailRedact, isEmpty);
    expect(nodes[6].guardrailBlockedTerms, isEmpty);
    expect(nodes.last.runtimeMaxSteps, 12);
    expect(nodes.last.runtimeTimeoutSeconds, 180);
    expect(nodes[2].sourceIndex, 0);
    expect(nodes[3].sourceIndex, 1);
    expect(nodes[4].sourceIndex, 0);
    expect(nodes[5].sourceIndex, 1);
    expect(nodes[2].title, 'lookup');
    expect(nodes[2].description, 'http · Find an order · Human approval required');
    expect(nodes[2].toolType, 'http');
    expect(nodes[2].toolDescription, 'Find an order');
    expect(nodes[2].needsApproval, isTrue);
    expect(nodes[2].toolConfig, {'knowledge': 'support', 'retrieval': {'method': 'hybrid', 'topK': 8}});
    expect(nodes[3].title, 'notify');
    expect(nodes[4].kind, AgentBlueprintNodeKind.skill);
    expect(nodes.last.kind, AgentBlueprintNodeKind.runtime);
    expect(nodes.first.agentPersona['role'], 'Support agent');
  });

  test('identifies saved-agent tool bindings as delegation without creating edges', () {
    final nodes = agentBlueprintNodes({
      'tools': [
        {'name': 'delegate', 'type': 'agent', 'config': {'agent': 'support-agent'}},
        {'name': 'incomplete_delegate', 'type': 'agent', 'config': {}},
      ],
    });
    final tools = nodes.where((node) => node.kind == AgentBlueprintNodeKind.tool).toList();

    expect(tools[0].isDelegation, isTrue);
    expect(tools[0].delegationAgentId, 'support-agent');
    expect(tools[0].status, AgentBlueprintNodeStatus.configured);
    expect(tools[0].description, contains('Delegation'));
    expect(tools[1].isDelegation, isTrue);
    expect(tools[1].delegationAgentId, isNull);
    expect(tools[1].status, AgentBlueprintNodeStatus.needsConfiguration);
    expect(nodes.every((node) => node.id != 'edge:delegate'), isTrue);
  });

  test('projects canonical guardrail fields without sharing mutable lists', () {
    final redact = <String>['email', 'phone'];
    final blockedTerms = <String>['internal only'];
    final nodes = agentBlueprintNodes({
      'options': {
        'guardrails': {
          'maxOutputChars': 2500,
          'redact': redact,
          'blockedTerms': blockedTerms,
        },
      },
    });
    final guardrails = nodes.firstWhere(
      (node) => node.kind == AgentBlueprintNodeKind.guardrails,
    );
    redact.add('card');
    blockedTerms.add('changed');
    expect(guardrails.guardrailMaxOutputChars, 2500);
    expect(guardrails.guardrailRedact, ['email', 'phone']);
    expect(guardrails.guardrailBlockedTerms, ['internal only']);
  });

  test('projects approval from canonical requireApproval tool names', () {
    final nodes = agentBlueprintNodes({
      'tools': [
        {'name': 'lookup', 'type': 'http', 'needsApproval': false},
        {'name': 'send', 'type': 'http', 'needsApproval': false},
      ],
      'requireApproval': ['send'],
    });
    final tools = nodes.where((node) => node.kind == AgentBlueprintNodeKind.tool).toList();
    expect(tools.map((node) => node.needsApproval), [false, true]);
  });

  test('recognizes legacy per-tool approval during migration', () {
    final nodes = agentBlueprintNodes({
      'tools': [
        {'name': 'send', 'type': 'http', 'needsApproval': true},
      ],
    });
    expect(nodes.firstWhere((node) => node.kind == AgentBlueprintNodeKind.tool).needsApproval, isTrue);
  });

  test('agent persona projection is detached from the source document', () {
    final persona = <String, dynamic>{
      'role': 'Research assistant',
      'boundaries': <String>['Do not invent sources'],
    };
    final nodes = agentBlueprintNodes({
      'options': {'persona': persona},
    });
    persona['role'] = 'Changed';
    (persona['boundaries'] as List<String>).add('New boundary');
    expect(nodes.first.agentPersona['role'], 'Research assistant');
    expect(nodes.first.agentPersona['boundaries'], ['Do not invent sources']);
  });

  test('does not invent knowledge, memory or policy blocks from unknown JSON', () {
    final nodes = agentBlueprintNodes({
      'id': 'legacy',
      'options': {'memory': {'store': 'old-memory'}, 'custom': true},
    });

    expect(nodes.map((node) => node.id), ['agent', 'model', 'guardrails', 'runtime']);
    expect(nodes.last.runtimeMaxSteps, isNull);
    expect(nodes.last.runtimeTimeoutSeconds, isNull);
  });

  test('omits absent optional capability blocks', () {
    final nodes = agentBlueprintNodes({'id': 'chat-only'});
    expect(nodes.map((node) => node.id), ['agent', 'model', 'runtime']);
  });

  test('capability source indexes address parsed entries, not malformed raw values', () {
    final nodes = agentBlueprintNodes({
      'tools': [null, {'name': 'first', 'type': 'http'}, 'ignored', {'name': 'second', 'type': 'mcp'}],
      'skills': [null, 'published-a', 42, 'published-b'],
    });
    final tools = nodes.where((node) => node.kind == AgentBlueprintNodeKind.tool).toList();
    final skills = nodes.where((node) => node.kind == AgentBlueprintNodeKind.skill).toList();
    expect(tools.map((node) => node.sourceIndex), [0, 1]);
    expect(skills.map((node) => node.sourceIndex), [0, 1]);
  });
  
  test('connector config projection is detached from the source document', () {
    final config = <String, dynamic>{
      'retrieval': <String, dynamic>{'method': 'hybrid'},
    };
    final nodes = agentBlueprintNodes({
      'tools': [
        {'name': 'search', 'type': 'rag-search', 'config': config},
      ],
    });
    (config['retrieval'] as Map)['method'] = 'bm25';
    expect(
      (nodes[2].toolConfig['retrieval'] as Map)['method'],
      'hybrid',
    );
  });
}
