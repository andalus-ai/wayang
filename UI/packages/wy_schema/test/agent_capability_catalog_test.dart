import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_capability_catalog.dart';
import 'package:wy_definition/agent_blueprint/agent_catalog_model.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';

void main() {
  testWidgets('filters tools by label, type, category and description', (
    tester,
  ) async {
    final added = <String>[];

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: AgentCapabilityCatalog(
              toolCatalog: Future.value(const [
                AgentToolCatalogItem(
                  type: 'http',
                  label: 'HTTP request',
                  description: 'Call a REST endpoint',
                  category: 'Network',
                  source: 'built-in',
                ),
                AgentToolCatalogItem(
                  type: 'sql-query',
                  label: 'SQL query',
                  description: 'Read relational data',
                  category: 'Database',
                  source: 'plugin',
                ),
              ]),
              skillCatalog: Future.value(const ['research', 'support-policy']),
              configuredTools: const [],
              configuredSkills: const [],
              onAddTool: added.add,
              onRemoveTool: (_) {},
              onAddSkill: (_) {},
              onRemoveSkill: (_) {},
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.byKey(const ValueKey('blueprint-tool-catalog')));
    await tester.pumpAndSettle();
    expect(find.text('HTTP request'), findsOneWidget);
    expect(find.text('SQL query'), findsOneWidget);
    final draggable = tester.widget<Draggable<AgentCatalogDragData>>(
      find.byKey(const ValueKey('blueprint-drag-tool-http')),
    );
    expect(draggable.data?.kind, AgentCatalogItemKind.tool);
    expect(draggable.data?.identifier, 'http');

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-tool-search')),
      'database',
    );
    await tester.pumpAndSettle();
    expect(find.text('SQL query'), findsOneWidget);
    expect(find.text('HTTP request'), findsNothing);

    await tester.tap(find.byTooltip('Clear search'));
    await tester.pumpAndSettle();
    expect(find.text('HTTP request'), findsOneWidget);

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-tool-search')),
      'database',
    );
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('blueprint-add-tool-sql-query')),
    );
    expect(added, ['sql-query']);
  });

  testWidgets('filters published skills and explains empty results', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: AgentCapabilityCatalog(
            toolCatalog: Future.value(const []),
            skillCatalog: Future.value(const ['research', 'support-policy']),
            configuredTools: const [],
            configuredSkills: const [],
            onAddTool: (_) {},
            onRemoveTool: (_) {},
            onAddSkill: (_) {},
            onRemoveSkill: (_) {},
          ),
        ),
      ),
    );

    await tester.tap(find.byKey(const ValueKey('blueprint-skill-catalog')));
    await tester.pumpAndSettle();
    expect(find.text('research'), findsOneWidget);
    expect(find.text('support-policy'), findsOneWidget);

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-skill-search')),
      'compliance',
    );
    await tester.pumpAndSettle();
    expect(
      find.text('No published skills match “compliance”.'),
      findsOneWidget,
    );
    expect(find.text('research'), findsNothing);
  });

  testWidgets('adds catalog entries and removes only the selected references', (
    tester,
  ) async {
    final addedTools = <String>[];
    final removedTools = <int>[];
    final addedSkills = <String>[];
    final removedSkills = <int>[];

    final configuredTools = [
      const AgentNode(
        id: 'tool:0:lookup',
        title: 'lookup',
        description: 'http · Find an order',
        zone: AgentZone.actions,
        kind: AgentNodeKind.tool,
        sourceIndex: 0,
      ),
    ];
    final configuredSkills = [
      const AgentNode(
        id: 'skill:0:refund-policy',
        title: 'refund-policy',
        description: 'Published skill reference',
        zone: AgentZone.skills,
        kind: AgentNodeKind.skill,
        sourceIndex: 0,
      ),
    ];

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: AgentCapabilityCatalog(
              toolCatalog: Future.value(const [
                AgentToolCatalogItem(
                  type: 'http',
                  label: 'HTTP request',
                  description: 'Call an endpoint',
                  category: 'Network',
                  source: 'built-in',
                ),
              ]),
              skillCatalog: Future.value(const ['refund-policy', 'research']),
              configuredTools: configuredTools,
              configuredSkills: configuredSkills,
              onAddTool: addedTools.add,
              onRemoveTool: removedTools.add,
              onAddSkill: addedSkills.add,
              onRemoveSkill: removedSkills.add,
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.byKey(const ValueKey('blueprint-tool-catalog')));
    await tester.pumpAndSettle();
    expect(find.text('lookup'), findsOneWidget);
    await tester.tap(find.byTooltip('Add HTTP request'));
    expect(addedTools, ['http']);
    await tester.tap(find.byTooltip('Remove lookup'));
    expect(removedTools, [0]);

    await tester.tap(find.byKey(const ValueKey('blueprint-skill-catalog')));
    await tester.pumpAndSettle();
    expect(find.text('refund-policy'), findsOneWidget);
    await tester.tap(find.byTooltip('Attach research'));
    expect(addedSkills, ['research']);
    await tester.tap(find.byTooltip('Remove refund-policy'));
    expect(removedSkills, [0]);
  });

  testWidgets('catalog load errors leave configured references available', (
    tester,
  ) async {
    var removedIndex;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: AgentCapabilityCatalog(
              toolCatalog: Future.error(StateError('offline')),
              skillCatalog: Future.error(StateError('offline')),
              configuredTools: const [
                AgentNode(
                  id: 'tool:0:legacy',
                  title: 'legacy',
                  description: 'Existing tool',
                  zone: AgentZone.actions,
                  kind: AgentNodeKind.tool,
                  sourceIndex: 0,
                ),
              ],
              configuredSkills: const [],
              onAddTool: (_) {},
              onRemoveTool: (index) => removedIndex = index,
              onAddSkill: (_) {},
              onRemoveSkill: (_) {},
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('blueprint-tool-catalog')));
    await tester.pumpAndSettle();
    expect(find.text('legacy'), findsOneWidget);
    expect(
      find.textContaining('Connector catalog unavailable'),
      findsOneWidget,
    );
    await tester.tap(find.byTooltip('Remove legacy'));
    expect(removedIndex, 0);
  });
}
