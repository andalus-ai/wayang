import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_capability_catalog.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_catalog_model.dart';

void main() {
  testWidgets('filters tools by label, type, category and description',
      (tester) async {
    final added = <String>[];

    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: AgentBlueprintCapabilityCatalog(
          toolCatalog: Future.value(const [
            AgentBlueprintToolCatalogItem(
              type: 'http',
              label: 'HTTP request',
              description: 'Call a REST endpoint',
              category: 'Network',
              source: 'built-in',
            ),
            AgentBlueprintToolCatalogItem(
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
    ));

    await tester.tap(find.byKey(const ValueKey('blueprint-tool-catalog')));
    await tester.pumpAndSettle();
    expect(find.text('HTTP request'), findsOneWidget);
    expect(find.text('SQL query'), findsOneWidget);

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-tool-search')),
      'database',
    );
    await tester.pumpAndSettle();
    expect(find.text('SQL query'), findsOneWidget);
    expect(find.text('HTTP request'), findsNothing);

    await tester.tap(find.byKey(const ValueKey('blueprint-add-tool-sql-query')));
    expect(added, ['sql-query']);
  });

  testWidgets('filters published skills and explains empty results',
      (tester) async {
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: AgentBlueprintCapabilityCatalog(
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
    ));

    await tester.tap(find.byKey(const ValueKey('blueprint-skill-catalog')));
    await tester.pumpAndSettle();
    expect(find.text('research'), findsOneWidget);
    expect(find.text('support-policy'), findsOneWidget);

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-skill-search')),
      'compliance',
    );
    await tester.pumpAndSettle();
    expect(find.text('No published skills match “compliance”.'), findsOneWidget);
    expect(find.text('research'), findsNothing);
  });
}
