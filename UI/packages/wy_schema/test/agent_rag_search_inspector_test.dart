import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';
import 'package:wy_definition/agent_blueprint/agent_rag_search_inspector.dart';

void main() {
  testWidgets(
    'edits documented rag-search fields while retaining unknown config',
    (tester) async {
      Map<String, dynamic>? changed;
      const node = AgentNode(
        id: 'tool:0:search',
        title: 'search',
        description: 'rag-search',
        zone: AgentZone.actions,
        kind: AgentNodeKind.tool,
        sourceIndex: 0,
        toolType: 'rag-search',
        toolConfig: {
          'knowledge': 'support',
          'custom': 'preserve',
          'retrieval': {'method': 'bm25', 'topK': 5, 'future': true},
        },
      );

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: AgentRagSearchInspector(
                node: node,
                onChanged: (_, config) => changed = config,
              ),
            ),
          ),
        ),
      );

      await tester.enterText(
        find.byKey(
          const ValueKey('blueprint-rag-knowledge-tool:0:search-support'),
        ),
        'orders',
      );
      await tester.testTextInput.receiveAction(TextInputAction.done);
      await tester.pump();
      expect(changed?['knowledge'], 'orders');
      expect(changed?['custom'], 'preserve');
      expect(changed?['retrieval'], {
        'method': 'bm25',
        'topK': 5,
        'future': true,
      });

      await tester.tap(
        find.byKey(const ValueKey('blueprint-rag-method-tool:0:search-bm25')),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.text('Hybrid · keyword + semantic').last);
      await tester.pump();
      expect(changed?['retrieval'], {
        'method': 'hybrid',
        'topK': 5,
        'future': true,
      });
    },
  );
}
