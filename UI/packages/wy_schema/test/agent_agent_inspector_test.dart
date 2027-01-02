import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../wy_agent_plugin/lib/agent_blueprint/agent_agent_inspector.dart';
import '../../wy_agent_plugin/lib/agent_blueprint/agent_model.dart';

void main() {
  testWidgets(
    'applies identity and behavior fields through one explicit action',
    (tester) async {
      Map<String, Object?>? changed;
      const node = AgentNode(
        id: 'agent',
        title: 'Support',
        description: 'Agent identity and behavior',
        zone: AgentZone.identity,
        kind: AgentNodeKind.agent,
        agentName: 'Support',
        agentPersona: {
          'role': 'Support assistant',
          'tone': 'Calm',
          'language': 'English',
          'boundaries': ['Do not guess'],
        },
        systemPrompt: 'Answer accurately.',
        inputTemplate: '{{ input }}',
      );

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: AgentInspector(
                node: node,
                onChanged:
                    ({
                      required name,
                      required role,
                      required tone,
                      required language,
                      required boundaries,
                      required systemPrompt,
                      required inputTemplate,
                    }) {
                      changed = {
                        'name': name,
                        'role': role,
                        'tone': tone,
                        'language': language,
                        'boundaries': boundaries,
                        'systemPrompt': systemPrompt,
                        'inputTemplate': inputTemplate,
                      };
                    },
              ),
            ),
          ),
        ),
      );

      await tester.enterText(
        find.byKey(const ValueKey('blueprint-agent-name-agent')),
        'New support',
      );
      await tester.enterText(
        find.byKey(const ValueKey('blueprint-agent-role-agent')),
        'Order specialist',
      );
      await tester.enterText(
        find.byKey(const ValueKey('blueprint-agent-system-prompt-agent')),
        'Use verified order data.',
      );
      await tester.tap(
        find.byKey(const ValueKey('blueprint-apply-agent-behavior')),
      );
      await tester.pump();

      expect(changed?['name'], 'New support');
      expect(changed?['role'], 'Order specialist');
      expect(changed?['tone'], 'Calm');
      expect(changed?['language'], 'English');
      expect(changed?['boundaries'], ['Do not guess']);
      expect(changed?['systemPrompt'], 'Use verified order data.');
      expect(changed?['inputTemplate'], '{{ input }}');
    },
  );
}
