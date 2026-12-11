import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_model.dart';

void main() {
  test('projects only known configured agent fields into blueprint blocks', () {
    final nodes = agentBlueprintNodes({
      'id': 'support',
      'name': 'Support assistant',
      'model': 'provider/model',
      'tools': [{'name': 'lookup'}],
      'skills': ['refund-policy', 'tone'],
      'options': {'guardrails': {'maxOutputChars': 2000}},
      'maxSteps': 12,
      'unknownFutureField': {'keep': true},
    });

    expect(nodes.map((node) => node.id), [
      'agent', 'model', 'tools', 'skills', 'guardrails', 'runtime',
    ]);
    expect(nodes.first.title, 'Support assistant');
    expect(nodes.first.zone, AgentBlueprintZone.identity);
    expect(nodes.last.kind, AgentBlueprintNodeKind.runtime);
  });

  test('does not invent knowledge or memory blocks from unknown JSON', () {
    final nodes = agentBlueprintNodes({
      'id': 'legacy',
      'options': {'memory': {'store': 'old-memory'}, 'custom': true},
    });

    expect(nodes.map((node) => node.id), ['agent']);
  });

  test('omits absent optional capability blocks', () {
    final nodes = agentBlueprintNodes({'id': 'chat-only'});
    expect(nodes.map((node) => node.id), ['agent']);
  });
}
