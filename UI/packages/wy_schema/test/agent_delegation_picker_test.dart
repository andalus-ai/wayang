import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_catalog_model.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';
import 'package:wy_definition/agent_blueprint/agent_tool_inspector.dart';

void main() {
  const node = AgentNode(
    id: 'tool:0:delegate',
    title: 'delegate',
    description: 'Delegation',
    zone: AgentZone.actions,
    kind: AgentNodeKind.tool,
    sourceIndex: 0,
    toolType: 'agent',
    toolConfig: {'agent': 'current-callee', 'apiKey': 'never-render-this'},
  );

  testWidgets(
    'searches saved agents and emits only the selected canonical ID',
    (tester) async {
      final changes = <List<Object>>[];
      var loadCount = 0;
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: AgentToolInspector(
                node: node,
                onChanged: (_, __, ___, ____) {},
                loadSavedAgents: () async {
                  loadCount++;
                  return const [
                    AgentSavedAgent(
                      id: 'parent-agent',
                      name: 'Parent agent',
                      projectId: 'current',
                      projectName: 'Current project',
                    ),
                    AgentSavedAgent(
                      id: 'support-agent',
                      name: 'Support assistant',
                      projectId: 'shared',
                      projectName: 'Shared project',
                    ),
                  ];
                },
                onDelegationChanged: (index, id) => changes.add([index, id]),
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(loadCount, 1);
      expect(
        find.text('Saved agent reference: current-callee'),
        findsOneWidget,
      );
      expect(find.textContaining('never-render-this'), findsNothing);
      await tester.tap(
        find.byKey(const ValueKey('blueprint-delegation-agent-picker')),
      );
      await tester.pumpAndSettle();
      expect(find.text('Choose a saved agent'), findsOneWidget);

      await tester.enterText(
        find.byKey(const ValueKey('blueprint-delegation-agent-search')),
        'shared',
      );
      await tester.pumpAndSettle();
      expect(find.text('Support assistant'), findsOneWidget);
      expect(find.text('Parent agent'), findsNothing);
      await tester.tap(find.text('Support assistant'));
      await tester.pumpAndSettle();

      expect(changes, [
        [0, 'support-agent'],
      ]);
    },
  );

  testWidgets('preserves an unavailable reference when catalog loading fails', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: AgentToolInspector(
              node: node,
              onChanged: (_, __, ___, ____) {},
              loadSavedAgents: () => Future<List<AgentSavedAgent>>.error(
                StateError('catalog unavailable'),
              ),
              onDelegationChanged: (_, __) {},
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Saved agent reference: current-callee'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('blueprint-delegation-catalog-error')),
      findsOneWidget,
    );
    expect(
      find.byKey(const ValueKey('blueprint-delegation-agent-picker')),
      findsNothing,
    );
  });
}
