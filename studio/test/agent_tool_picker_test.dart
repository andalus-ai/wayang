import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/data/agent_form.dart';
import 'package:wayang_studio/data/studio_modes.dart';
import 'package:wayang_studio/features/definitions/agent_builder.dart';

void tall(WidgetTester tester) {
  tester.view.physicalSize = const Size(900, 4000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
}

String _doc(Map<String, dynamic> config) => jsonEncode({
      'id': 'triage',
      'name': 'Triage',
      'model': 'provider/model',
      'custom': {'flag': true},
      'tools': [
        {'name': 'ask', 'type': 'agent', 'description': 'Ask the billing agent', 'config': config},
      ],
    });

AgentChoice _a(String id, String name, [String? project]) => AgentChoice(id: id, name: name, projectId: project, projectName: project);

Map<String, dynamic> _read(TextEditingController c) => Map<String, dynamic>.from(jsonDecode(c.text) as Map);

Future<TextEditingController> _pump(WidgetTester tester, String text, {Future<List<AgentChoice>> Function()? loadAgentChoices, String id = 'triage'}) async {
  final controller = TextEditingController(text: text);
  addTearDown(controller.dispose);
  tall(tester);
  await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: controller, id: id, loadAgentChoices: loadAgentChoices))));
  await tester.pumpAndSettle();
  return controller;
}

void main() {
  testWidgets('an agent tool offers the saved agents except the one being edited, and choosing one sets config.agent', (tester) async {
    final c = await _pump(tester, _doc({'keep': 1}), loadAgentChoices: () async => [_a('billing', 'Billing', 'Finance'), _a('triage', 'Triage'), _a('legal', 'Legal', 'Ops')]);

    expect(find.byKey(const ValueKey('agent-settings-ask')), findsOneWidget);
    expect(find.text('Choose the agent this tool calls.'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('agent-ask-callee-0')));
    await tester.pumpAndSettle();
    expect(find.text('Billing · Finance (billing)'), findsWidgets);
    expect(find.text('Legal · Ops (legal)'), findsWidgets);
    expect(find.text('Triage (triage)'), findsNothing, reason: 'an agent cannot call itself, so it is not offered');

    await tester.tap(find.text('Billing · Finance (billing)').last);
    await tester.pumpAndSettle();

    final doc = _read(c);
    final tool = (doc['tools'] as List).single as Map;
    expect((tool['config'] as Map)['agent'], 'billing');
    expect((tool['config'] as Map)['keep'], 1);
    expect(doc['custom'], {'flag': true});
    expect(find.byKey(const ValueKey('agent-ask-callee-problem')), findsNothing);
  });

  testWidgets('a callee that is not saved is flagged and the stored value is kept', (tester) async {
    final c = await _pump(tester, _doc({'agent': 'ghost'}), loadAgentChoices: () async => [_a('billing', 'Billing')]);

    expect(find.text('No saved agent has this id. Save it first or pick another.'), findsOneWidget);
    final tool = (_read(c)['tools'] as List).single as Map;
    expect((tool['config'] as Map)['agent'], 'ghost');
  });

  testWidgets('an agent that points at itself is flagged', (tester) async {
    await _pump(tester, _doc({'agent': 'triage'}), loadAgentChoices: () async => [_a('billing', 'Billing'), _a('triage', 'Triage')]);
    expect(find.text('An agent cannot call itself.'), findsOneWidget);
  });

  testWidgets('without a list of agents the callee is a plain id field', (tester) async {
    final c = await _pump(tester, _doc({}));
    expect(find.byKey(const ValueKey('agent-ask-callee')), findsNothing);
    await tester.enterText(find.byKey(const ValueKey('agent-ask-callee-0')), ' billing ');
    await tester.pump();
    final tool = (_read(c)['tools'] as List).single as Map;
    expect((tool['config'] as Map)['agent'], 'billing');
  });

  testWidgets('a failed lookup falls back to the plain id field', (tester) async {
    await _pump(tester, _doc({'agent': 'billing'}), loadAgentChoices: () async => throw StateError('offline'));
    expect(find.byType(DropdownButtonFormField<String>), findsNothing);
    expect(find.byKey(const ValueKey('agent-ask-callee-0')), findsOneWidget);
  });

  testWidgets('other tool types do not get the agent card', (tester) async {
    await _pump(tester, jsonEncode({'id': 'a', 'tools': [{'name': 'x', 'type': 'http', 'config': {}}]}), loadAgentChoices: () async => [_a('billing', 'Billing')]);
    expect(find.byKey(const ValueKey('agent-settings-x')), findsNothing);
  });

  test('tool hints ask for a callee on an agent tool and accept a plain id', () {
    expect(toolHints(const AgentToolForm(name: 'ask', type: 'agent')), isNotEmpty);
    expect(toolHints(const AgentToolForm(name: 'ask', type: 'agent', config: {'agent': ''})), isNotEmpty);
    expect(toolHints(const AgentToolForm(name: 'ask', type: 'agent', config: {'agent': 'two words'})), isNotEmpty);
    expect(toolHints(const AgentToolForm(name: 'ask', type: 'agent', config: {'agent': 'billing'})), isEmpty);
  });
}
