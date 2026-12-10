import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_schema/definitions/agent_builder.dart';

void main() {
  testWidgets('guided editor navigates real sections without mutating draft',
      (tester) async {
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
    expect(
      (savedDraft['options'] as Map)['memory'],
      {'store': 'customer-context', 'turns': 5},
    );
    expect(savedDraft['name'], 'Support');
  });
}
