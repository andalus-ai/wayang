import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';
import 'package:wy_definition/agent_blueprint/agent_tool_inspector.dart';

void main() {
  testWidgets(
    'edits supported tool metadata without exposing connector config',
    (tester) async {
      final changes = <List<Object>>[];
      const node = AgentNode(
        id: 'tool:0:lookup',
        title: 'lookup',
        description: 'http · Find an order',
        zone: AgentZone.actions,
        kind: AgentNodeKind.tool,
        sourceIndex: 0,
        toolType: 'http',
        toolDescription: 'Find an order',
        needsApproval: false,
      );

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: AgentToolInspector(
                node: node,
                onChanged: (index, name, description, approval) {
                  changes.add([index, name, description, approval]);
                },
              ),
            ),
          ),
        ),
      );

      await tester.enterText(
        find.byKey(const ValueKey('blueprint-tool-name-tool:0:lookup')),
        'find-order',
      );
      await tester.tap(
        find.byKey(const ValueKey('blueprint-apply-tool-changes')),
      );
      await tester.pump();
      expect(changes, hasLength(1));
      expect(changes.single, [0, 'find-order', 'Find an order', false]);

      await tester.tap(
        find.byKey(const ValueKey('blueprint-tool-approval-tool:0:lookup')),
      );
      await tester.pump();
      expect(changes.last, [0, 'find-order', 'Find an order', true]);
      expect(find.textContaining('Connector settings'), findsNothing);
      expect(
        find.textContaining('does not pause for a human decision'),
        findsOneWidget,
      );
    },
  );
}
