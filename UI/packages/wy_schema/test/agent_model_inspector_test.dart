import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';
import 'package:wy_definition/agent_blueprint/agent_model_inspector.dart';

void main() {
  testWidgets('applies the opaque legacy model string explicitly', (
    tester,
  ) async {
    String? changed;
    const node = AgentNode(
      id: 'model',
      title: 'legacy-model-id',
      description: 'Legacy model identifier',
      zone: AgentZone.reasoning,
      kind: AgentNodeKind.model,
      modelIdentifier: 'legacy-model-id',
    );

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: AgentModelInspector(
            node: node,
            onChanged: (value) => changed = value,
          ),
        ),
      ),
    );

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-legacy-model-identifier')),
      'provider-local/model-v2',
    );
    await tester.tap(
      find.byKey(const ValueKey('blueprint-apply-model-identifier')),
    );
    await tester.pump();

    expect(changed, 'provider-local/model-v2');
    expect(find.textContaining('provider is not inferred'), findsOneWidget);
  });
}
