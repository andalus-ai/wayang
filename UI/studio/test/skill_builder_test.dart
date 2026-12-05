import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import '../../packages/wy_agent_plugin/lib/agent/agent_form.dart';
import '../../packages/wy_schema/lib/definitions/agent_builder.dart';

Map<String, dynamic> _doc(TextEditingController c) =>
    jsonDecode(c.text) as Map<String, dynamic>;

Future<void> _fromCatalog(WidgetTester t, String type) async {
  await _tap(t, find.byKey(const ValueKey('tool-catalog')));
  await t.tap(find.byKey(ValueKey('suggest-$type')));
  await t.pumpAndSettle();
  testWidgets(
      'skill requirements can be selected from the connector catalog and preserve requirement metadata',
      (tester) async {
    _tall(tester);
    final c = TextEditingController(
        text: jsonEncode({
      'id': 'customer-support',
      'instructions': 'Help customers.',
      'requires': [
        {'type': 'slack', 'description': 'notify the team'}
      ],
      'custom': {'keep': true},
    }));
    await tester.pumpWidget(MaterialApp(
        home: Scaffold(
            body: AgentBuilder(
      controller: c,
      skill: true,
      id: 'customer-support',
      loadToolTypes: () async => [
        ToolTypeInfo.fromJson({'type': 'slack', 'category': 'Chat'})!,
        ToolTypeInfo.fromJson({'type': 'github', 'category': 'Development'})!,
      ],
    ))));
    await tester.pumpAndSettle();
    expect(
        find.byKey(const ValueKey('skill-requirement-slack')), findsOneWidget);
    expect(find.byKey(const ValueKey('add-skill-requirement-github')),
        findsOneWidget);
    await _tap(
        tester, find.byKey(const ValueKey('add-skill-requirement-github')));
    final doc = _doc(c);
    expect(doc['requires'], [
      {'type': 'slack', 'description': 'notify the team'},
      {'type': 'github'},
    ]);
    expect(doc['custom'], {'keep': true});
    expect(find.textContaining('do not add tools'), findsOneWidget);
  });
}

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
  test('skill hints mirror the server checks and the preview matches its shape',
      () {
    expect(skillHints({'id': 's'}), isNotEmpty);
    expect(skillHints({'instructions': '  '}), isNotEmpty);
    expect(
        skillHints({'instructions': 'x' * (maxSkillInstructions + 1)}).single,
        contains('limit'));
    expect(
        skillHints({
          'instructions': 'Do it.',
          'tools': [
            {'name': 'a', 'type': 'http'},
            {'name': 'a', 'type': 'http'}
          ]
        }).single,
        contains('twice'));
    expect(skillHints({'instructions': 'Do it.'}), isEmpty);
    expect(skillPreview({'name': 'Refunds', 'instructions': ' Refund. '}, 'r'),
        '## Skill: Refunds\nRefund.');
    expect(skillPreview({'instructions': 'x'}, 'r'), '## Skill: r\nx');
  });

  test(
      'requires are read, written de-duplicated with their other keys kept, and removed when empty',
      () {
    final doc = {
      'id': 's',
      'requires': [
        {'type': 'slack', 'description': 'to notify'},
        'junk'
      ]
    };
    expect(readRequires(doc), ['slack']);
    final out = withRequires(doc, ['slack', ' crm ', 'slack', '']);
    expect(out['requires'], [
      {'type': 'slack', 'description': 'to notify'},
      {'type': 'crm'}
    ]);
    expect(withRequires(out, []).containsKey('requires'), false);
    expect(
        skillHints({
          'instructions': 'x',
          'requires': [
            {'type': 'Bad Type'}
          ]
        }).single,
        contains('not a connector type'));
  });

  test('suggestions never carry a credential and unique names are kept', () {
    for (final s in toolSuggestions()) {
      expect(toolHints(s.tool).where((h) => h.contains('credential')), isEmpty,
          reason: s.label);
    }
    final a = uniqueTool(const AgentToolForm(name: 'call_api', type: 'http'),
        [const AgentToolForm(name: 'call_api')]);
    expect(a.name, 'call_api_2');
    expect(uniqueTool(a, [const AgentToolForm(name: 'call_api'), a]).name,
        'call_api_2_2');
    expect(uniqueTool(const AgentToolForm(name: 'x'), const []).name, 'x');
  });

  test(
      'reusable tools are de-duplicated by name and type, and incomplete tools are skipped',
      () {
    final r = reusableTools({
      'agent a': {
        'tools': [
          {'name': 'lookup', 'type': 'http'},
          {'name': 'nameless'}
        ]
      },
      'skill s': {
        'tools': [
          {'name': 'lookup', 'type': 'http'},
          {'name': 'search', 'type': 'rag-search'}
        ]
      },
    });
    expect([for (final x in r) '${x.source}:${x.tool.name}'],
        ['agent a:lookup', 'skill s:search']);
  });

  testWidgets(
      'skill form edits instructions, adds suggested tools with unique names and keeps other keys',
      (tester) async {
    _tall(tester);
    final c = TextEditingController(text: '{"id":"s","name":"S","extra":1}');
    await tester.pumpWidget(MaterialApp(
        home:
            Scaffold(body: AgentBuilder(controller: c, skill: true, id: 's'))));
    expect(find.textContaining('Instructions are required'), findsOneWidget);
    await tester.enterText(
        find.byType(TextFormField).at(1), 'Refund within 30 days.');
    await tester.pump();
    expect(_doc(c)['instructions'], 'Refund within 30 days.');
    expect(_doc(c)['extra'], 1);
    expect(find.textContaining('Instructions are required'), findsNothing);

    await _fromCatalog(tester, 'http');
    await _fromCatalog(tester, 'http');
    final tools = (_doc(c)['tools'] as List).cast<Map>();
    expect([for (final t in tools) t['name']], ['call_api', 'call_api_2']);
    expect(tools.first['type'], 'http');
  });

  test('server tool types parse, templates become tools, and junk is skipped',
      () {
    final t = ToolTypeInfo.fromJson({
      'type': 'crm-lookup',
      'displayName': 'CRM lookup',
      'category': 'CRM',
      'source': 'crm',
      'template': {
        'name': 'find_customer',
        'description': 'Find a customer',
        'config': {'url': 'https://crm.example.com'},
        'parameters': {'type': 'object', 'properties': {}},
      },
    })!;
    final tool = t.toTool();
    expect([tool.name, tool.type, tool.config['url']],
        ['find_customer', 'crm-lookup', 'https://crm.example.com']);
    expect(tool.config['parameters'], {'type': 'object', 'properties': {}});
    final plain = ToolTypeInfo.fromJson({'type': 'slack'})!;
    expect([plain.label, plain.category, plain.toTool().name],
        ['slack', 'Other', 'slack']);
    expect(ToolTypeInfo.fromJson({'type': ''}), isNull);
    expect(ToolTypeInfo.fromJson('x'), isNull);
    expect(
        fallbackToolTypes().any((x) => x.type == 'http' && x.template != null),
        true);
  });

  testWidgets(
      'tool types from the server appear in the catalog menu, grouped, and extension types add a blank or templated tool',
      (tester) async {
    _tall(tester);
    final c = TextEditingController(text: '{"id":"s","instructions":"x"}');
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: AgentBuilder(
          controller: c,
          skill: true,
          id: 's',
          loadToolTypes: () async => [
            ToolTypeInfo.fromJson({
              'type': 'crm-lookup',
              'displayName': 'CRM lookup',
              'category': 'CRM',
              'source': 'crm'
            })!,
            ToolTypeInfo.fromJson({'type': 'slack', 'category': 'Chat'})!,
          ],
        ),
      ),
    ));
    await tester.pumpAndSettle();
    await _tap(tester, find.byKey(const ValueKey('tool-catalog')));
    expect(find.text('CRM'), findsOneWidget, reason: 'category header');
    expect(find.text('CHAT'), findsOneWidget);
    expect(find.textContaining('CRM lookup'), findsOneWidget);
    expect(find.byKey(const ValueKey('suggest-http')), findsNothing,
        reason: 'the server list replaces the built-in one');
    await tester.tap(find.byKey(const ValueKey('suggest-crm-lookup')));
    await tester.pumpAndSettle();
    final tool = (_doc(c)['tools'] as List).single as Map;
    expect([tool['name'], tool['type']], ['crm_lookup', 'crm-lookup']);
  });

  testWidgets('a tool another definition already has can be reused',
      (tester) async {
    _tall(tester);
    final c = TextEditingController(text: '{"id":"s","instructions":"x"}');
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: AgentBuilder(
          controller: c,
          skill: true,
          id: 's',
          loadReusable: () async => [
            const ReusableTool(
                'agent helper',
                AgentToolForm(
                    name: 'lookup', type: 'http', description: 'find'))
          ],
        ),
      ),
    ));
    await _tap(tester, find.byKey(const ValueKey('reuse-tool')));
    await tester.tap(find.text('lookup  (http)'));
    await tester.pumpAndSettle();
    expect((_doc(c)['tools'] as List).single['name'], 'lookup');
  });

  testWidgets('the agent form suggests published skills and adds one on tap',
      (tester) async {
    _tall(tester);
    final c =
        TextEditingController(text: '{"id":"a","model":"m","skills":["tone"]}');
    await tester.pumpWidget(MaterialApp(
        home: Scaffold(
            body: AgentBuilder(
                controller: c,
                loadSkillIds: () async => ['tone', 'refunds']))));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('skill-tone')), findsNothing,
        reason: 'already chosen');
    await _tap(tester, find.byKey(const ValueKey('skill-refunds')));
    expect(_doc(c)['skills'], ['tone', 'refunds']);
  });
}
