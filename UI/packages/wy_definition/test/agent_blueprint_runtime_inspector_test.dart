import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_model.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_runtime_inspector.dart';

void main() {
  testWidgets('applies bounded runtime limits explicitly', (tester) async {
    String? steps;
    String? timeout;
    const node = AgentBlueprintNode(
      id: 'runtime',
      title: 'Execution limits',
      description: 'Runtime defaults',
      zone: AgentBlueprintZone.trust,
      kind: AgentBlueprintNodeKind.runtime,
    );

    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: AgentBlueprintRuntimeInspector(
          node: node,
          onChanged: ({required maxSteps, required timeoutSeconds}) {
            steps = maxSteps;
            timeout = timeoutSeconds;
          },
        ),
      ),
    ));

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-runtime-max-steps')),
      '24',
    );
    await tester.enterText(
      find.byKey(const ValueKey('blueprint-runtime-timeout')),
      '900',
    );
    await tester.tap(find.byKey(const ValueKey('blueprint-apply-runtime-limits')));
    await tester.pump();

    expect(steps, '24');
    expect(timeout, '900');
  });

  testWidgets('does not apply out-of-range values', (tester) async {
    var applied = false;
    const node = AgentBlueprintNode(
      id: 'runtime',
      title: 'Execution limits',
      description: 'Runtime defaults',
      zone: AgentBlueprintZone.trust,
      kind: AgentBlueprintNodeKind.runtime,
    );

    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: AgentBlueprintRuntimeInspector(
          node: node,
          onChanged: ({required maxSteps, required timeoutSeconds}) {
            applied = true;
          },
        ),
      ),
    ));

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-runtime-max-steps')),
      '51',
    );
    await tester.tap(find.byKey(const ValueKey('blueprint-apply-runtime-limits')));
    await tester.pump();

    expect(applied, isFalse);
    expect(find.textContaining('whole number from 1 to 50'), findsOneWidget);
  });
}
