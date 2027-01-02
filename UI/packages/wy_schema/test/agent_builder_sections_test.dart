import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_schema/definitions/agent_builder.dart';

void main() {
  testWidgets('guided editor navigates real sections without mutating draft', (
    tester,
  ) async {
    final controller = TextEditingController(
      text: jsonEncode({
        'id': 'support-agent',
        'name': 'Support',
        'model': 'openai/gpt-4o',
        'systemPrompt': 'Help customers.',
        'options': {
          'memory': {'store': 'customer-context', 'turns': 5},
        },
        'tools': <Object>[],
      }),
    );
    addTearDown(controller.dispose);

    await tester.view.setPhysicalSize(const Size(1200, 1000));
    await tester.view.setDevicePixelRatio(1);
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            width: 1100,
            height: 900,
            child: AgentBuilder(controller: controller),
          ),
        ),
      ),
    );

    expect(find.text('Model (e.g. openai/gpt-4o)'), findsOneWidget);
    expect(find.text('Role'), findsOneWidget);

    await tester.tap(
      find.byKey(const ValueKey('agent-builder-section-capabilities')),
    );
    await tester.pumpAndSettle();
    expect(find.text('Skill ids'), findsOneWidget);
    expect(find.text('Tools'), findsOneWidget);

    await tester.tap(
      find.byKey(const ValueKey('agent-builder-section-guardrails')),
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('Guardrails'), findsOneWidget);
    expect(find.textContaining('Blocked terms'), findsOneWidget);

    await tester.tap(
      find.byKey(const ValueKey('agent-builder-section-runtime')),
    );
    await tester.pumpAndSettle();
    expect(find.text('Runtime limits'), findsOneWidget);

    final savedDraft = jsonDecode(controller.text) as Map<String, dynamic>;
    expect((savedDraft['options'] as Map)['memory'], {
      'store': 'customer-context',
      'turns': 5,
    });
    expect(savedDraft['name'], 'Support');
  });
  testWidgets(
    'guided editor rejects duplicate tool names without changing draft',
    (tester) async {
      final controller = TextEditingController(
        text: jsonEncode({
          'id': 'duplicate-tool-agent',
          'name': 'Agent',
          'model': 'provider/model',
          'tools': [
            {
              'name': 'send',
              'type': 'http',
              'config': {'path': '/send'},
            },
            {
              'name': 'lookup',
              'type': 'http',
              'config': {'path': '/lookup'},
            },
          ],
          'requireApproval': ['send'],
        }),
      );
      addTearDown(controller.dispose);

      await tester.view.setPhysicalSize(const Size(1200, 1000));
      await tester.view.setDevicePixelRatio(1);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 1100,
              height: 900,
              child: AgentBuilder(controller: controller),
            ),
          ),
        ),
      );

      await tester.tap(
        find.byKey(const ValueKey('agent-builder-section-capabilities')),
      );
      await tester.pumpAndSettle();

      await tester.enterText(
        find.byKey(const ValueKey('tool1-name-0')),
        'SEND',
      );
      await tester.pumpAndSettle();

      final draft = jsonDecode(controller.text) as Map<String, dynamic>;
      final tools = draft['tools'] as List;
      expect((tools[0] as Map)['name'], 'send');
      expect((tools[1] as Map)['name'], 'lookup');
      expect(draft['requireApproval'], ['send']);
    },
  );

  testWidgets(
    'starter template fills behavior without replacing other config',
    (tester) async {
      final controller = TextEditingController(
        text: jsonEncode({
          'id': 'existing-agent',
          'name': 'My Agent',
          'model': 'runtime/model-x',
          'systemPrompt': 'Previous instructions',
          'tools': [
            {
              'name': 'lookup',
              'type': 'http',
              'config': {'url': 'https://example.test'},
            },
          ],
          'options': {
            'memory': {'store': 'team-context', 'turns': 7},
            'customFlag': true,
          },
        }),
      );
      addTearDown(controller.dispose);

      await tester.view.setPhysicalSize(const Size(1200, 1000));
      await tester.view.setDevicePixelRatio(1);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 1100,
              height: 900,
              child: AgentBuilder(controller: controller),
            ),
          ),
        ),
      );

      await tester.tap(find.byKey(const ValueKey('agent-starter-templates')));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('agent-starter-template-customer-support')),
      );
      await tester.pumpAndSettle();
      expect(find.text('Replace current instructions?'), findsOneWidget);
      await tester.tap(
        find.byKey(const ValueKey('apply-agent-starter-template')),
      );
      await tester.pumpAndSettle();

      final draft = jsonDecode(controller.text) as Map<String, dynamic>;
      expect(draft['id'], 'existing-agent');
      expect(draft['name'], 'My Agent');
      expect(draft['model'], 'runtime/model-x');
      expect(draft['tools'], hasLength(1));
      expect((draft['options'] as Map)['memory'], {
        'store': 'team-context',
        'turns': 7,
      });
      expect((draft['options'] as Map)['customFlag'], isTrue);
      expect(draft['systemPrompt'], contains('Help customers'));
      expect(
        ((draft['options'] as Map)['persona'] as Map)['role'],
        'Customer support assistant',
      );
    },
  );

  testWidgets('setup overview reports draft completeness without mutating it', (
    tester,
  ) async {
    final controller = TextEditingController(
      text: jsonEncode({
        'id': 'draft-agent',
        'name': 'Research helper',
        'model': 'provider/model-id',
        'systemPrompt': '',
        'tools': <Object>[],
        'options': <String, Object>{},
      }),
    );
    addTearDown(controller.dispose);
    final original = controller.text;

    await tester.view.setPhysicalSize(const Size(1200, 1000));
    await tester.view.setDevicePixelRatio(1);
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            width: 1100,
            height: 900,
            child: AgentBuilder(controller: controller),
          ),
        ),
      ),
    );

    expect(find.byKey(const ValueKey('agent-setup-overview')), findsOneWidget);
    expect(find.text('2 of 3 core details set'), findsOneWidget);
    expect(find.text('Model reference'), findsOneWidget);
    expect(find.text('Capabilities'), findsOneWidget);
    expect(find.text('Optional'), findsOneWidget);
    expect(
      find.textContaining('does not verify model availability'),
      findsOneWidget,
    );
    expect(controller.text, original);
  });
}
