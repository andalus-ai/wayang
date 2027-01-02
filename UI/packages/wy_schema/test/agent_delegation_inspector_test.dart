import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';
import 'package:wy_definition/agent_blueprint/agent_tool_inspector.dart';

void main() {
  testWidgets(
    'shows the saved-agent reference without exposing arbitrary tool config',
    (tester) async {
      const node = AgentNode(
        id: 'tool:0:call_support_agent',
        title: 'call_support_agent',
        description: 'Delegation · Saved agent configured',
        zone: AgentZone.actions,
        kind: AgentNodeKind.tool,
        sourceIndex: 0,
        toolType: 'agent',
        toolDescription: 'Ask the support agent for help',
        toolConfig: {
          'agent': 'support-agent-id',
          'apiKey': 'must-not-be-rendered',
          'privateConfigField': 'also-must-not-be-rendered',
        },
      );

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: AgentToolInspector(
                node: node,
                onChanged: (_, __, ___, ____) {},
              ),
            ),
          ),
        ),
      );

      expect(find.text('Delegation'), findsOneWidget);
      expect(
        find.text('Saved agent reference: support-agent-id'),
        findsOneWidget,
      );
      expect(
        find.textContaining(
          'runtime support depends on the selected release target',
        ),
        findsOneWidget,
      );
      expect(
        find.textContaining('Basic or Pro tool configuration'),
        findsNothing,
      );
      expect(find.textContaining('must-not-be-rendered'), findsNothing);
      expect(find.textContaining('also-must-not-be-rendered'), findsNothing);
      expect(find.textContaining('privateConfigField'), findsNothing);
      expect(find.textContaining('apiKey'), findsNothing);
    },
  );

  testWidgets(
    'explains a missing callee without treating it as runtime validation',
    (tester) async {
      const node = AgentNode(
        id: 'tool:0:incomplete_delegate',
        title: 'incomplete_delegate',
        description: 'Delegation · Choose a saved agent',
        zone: AgentZone.actions,
        kind: AgentNodeKind.tool,
        sourceIndex: 0,
        toolType: 'agent',
        toolConfig: {'agent': '   '},
      );

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: AgentToolInspector(
                node: node,
                onChanged: (_, __, ___, ____) {},
              ),
            ),
          ),
        ),
      );

      expect(find.textContaining('No saved agent is selected'), findsOneWidget);
      expect(
        find.textContaining(
          'Choose the callee in the Basic or Pro tool configuration',
        ),
        findsOneWidget,
      );
      expect(
        find.textContaining(
          'runtime support depends on the selected release target',
        ),
        findsOneWidget,
      );
    },
  );
}
