import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_workspace_mode_selector.dart';

void main() {
  testWidgets('switches between Basic, Visual and Pro workspaces',
      (tester) async {
    AgentWorkspaceMode? selected;

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: AgentWorkspaceModeSelector(
            mode: AgentWorkspaceMode.basic,
            onChanged: (value) => selected = value,
          ),
        ),
      ),
    );

    expect(find.text('Basic'), findsOneWidget);
    expect(find.text('Visual'), findsOneWidget);
    expect(find.text('Pro'), findsOneWidget);
    expect(find.textContaining('Visual arranges configured capabilities'), findsOneWidget);

    await tester.tap(find.text('Pro'));
    await tester.pump();
    expect(selected, AgentWorkspaceMode.pro);

    selected = null;
    await tester.tap(find.text('Visual'));
    await tester.pump();
    expect(selected, AgentWorkspaceMode.visual);
  });
}
