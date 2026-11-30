import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/data/agent_form.dart';
import 'package:wayang_studio/features/definitions/agent_builder.dart';

Map<String, dynamic> _doc(TextEditingController c) => jsonDecode(c.text) as Map<String, dynamic>;

void _tall(WidgetTester t) {
  t.view.physicalSize = const Size(900, 2400);
  t.view.devicePixelRatio = 1;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
}

Future<void> _tap(WidgetTester t, Finder f) async {
  await t.ensureVisible(f);
  await t.pumpAndSettle();
  await t.tap(f);
  await t.pumpAndSettle();
}

void main() {
  test('skill hints mirror the server checks and the preview matches its shape', () {
    expect(skillHints({'id': 's'}), isNotEmpty);
    expect(skillHints({'instructions': '  '}), isNotEmpty);
    expect(skillHints({'instructions': 'x' * (maxSkillInstructions + 1)}).single, contains('limit'));
    expect(skillHints({'instructions': 'Do it.', 'tools': [{'name': 'a', 'type': 'http'}, {'name': 'a', 'type': 'http'}]}).single, contains('twice'));
    expect(skillHints({'instructions': 'Do it.'}), isEmpty);
    expect(skillPreview({'name': 'Refunds', 'instructions': ' Refund. '}, 'r'), '## Skill: Refunds\nRefund.');
    expect(skillPreview({'instructions': 'x'}, 'r'), '## Skill: r\nx');
  });

  test('suggestions never carry a credential and unique names are kept', () {
    for (final s in toolSuggestions()) {
      expect(toolHints(s.tool).where((h) => h.contains('credential')), isEmpty, reason: s.label);
    }
    final a = uniqueTool(const AgentToolForm(name: 'call_api', type: 'http'), [const AgentToolForm(name: 'call_api')]);
    expect(a.name, 'call_api_2');
    expect(uniqueTool(a, [const AgentToolForm(name: 'call_api'), a]).name, 'call_api_2_2');
    expect(uniqueTool(const AgentToolForm(name: 'x'), const []).name, 'x');
  });

  test('reusable tools are de-duplicated by name and type, and incomplete tools are skipped', () {
    final r = reusableTools({
      'agent a': {'tools': [{'name': 'lookup', 'type': 'http'}, {'name': 'nameless'}]},
      'skill s': {'tools': [{'name': 'lookup', 'type': 'http'}, {'name': 'search', 'type': 'rag-search'}]},
    });
    expect([for (final x in r) '${x.source}:${x.tool.name}'], ['agent a:lookup', 'skill s:search']);
  });

  testWidgets('skill form edits instructions, adds suggested tools with unique names and keeps other keys', (tester) async {
    _tall(tester);
    final c = TextEditingController(text: '{"id":"s","name":"S","extra":1}');
    await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: c, skill: true, id: 's'))));
    expect(find.textContaining('Instructions are required'), findsOneWidget);
    await tester.enterText(find.byType(TextFormField).at(1), 'Refund within 30 days.');
    await tester.pump();
    expect(_doc(c)['instructions'], 'Refund within 30 days.');
    expect(_doc(c)['extra'], 1);
    expect(find.textContaining('Instructions are required'), findsNothing);

    await _tap(tester, find.byKey(const ValueKey('suggest-http')));
    await _tap(tester, find.byKey(const ValueKey('suggest-http')));
    final tools = (_doc(c)['tools'] as List).cast<Map>();
    expect([for (final t in tools) t['name']], ['call_api', 'call_api_2']);
    expect(tools.first['type'], 'http');
  });

  testWidgets('a tool another definition already has can be reused', (tester) async {
    _tall(tester);
    final c = TextEditingController(text: '{"id":"s","instructions":"x"}');
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: AgentBuilder(
          controller: c,
          skill: true,
          id: 's',
          loadReusable: () async => [const ReusableTool('agent helper', AgentToolForm(name: 'lookup', type: 'http', description: 'find'))],
        ),
      ),
    ));
    await _tap(tester, find.byKey(const ValueKey('reuse-tool')));
    await tester.tap(find.text('lookup  (http)'));
    await tester.pumpAndSettle();
    expect((_doc(c)['tools'] as List).single['name'], 'lookup');
  });

  testWidgets('the agent form suggests published skills and adds one on tap', (tester) async {
    _tall(tester);
    final c = TextEditingController(text: '{"id":"a","model":"m","skills":["tone"]}');
    await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: c, loadSkillIds: () async => ['tone', 'refunds']))));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('skill-tone')), findsNothing, reason: 'already chosen');
    await _tap(tester, find.byKey(const ValueKey('skill-refunds')));
    expect(_doc(c)['skills'], ['tone', 'refunds']);
  });
}
