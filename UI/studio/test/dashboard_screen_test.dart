import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';
import 'package:wy_dashboard/dashboard/dashboard_screen.dart';
import 'package:wy_studio_runs/runs/core/run_view.dart';
import 'package:wy_studio_runs/runs/core/task_view.dart';
import 'package:wy_studio_runs/runs/execute_run_provider.dart';
import 'package:wy_studio_core/providers/definition_provider.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/providers/run_provider.dart';

void main() {
  ProviderContainer containerWithDashboardData() {
    return ProviderContainer(overrides: [
      studioModeProvider.overrideWith((ref) => StudioMode.all),
      runsProvider.overrideWith((ref) async => const <RunView>[]),
      tasksProvider.overrideWith((ref) async => const <TaskView>[
            TaskView(
                token: 'task-1',
                runId: 'run-1',
                nodeId: 'approval',
                kind: 'human',
                title: 'Review customer request',
                assignee: 'Operations'),
          ]),
      executesProvider.overrideWith((ref) async => true),
      for (final kind in DefinitionKind.values)
        definitionsProvider(kind)
            .overrideWith((ref) async => const <DefinitionSummary>[]),
    ]);
  }

  testWidgets(
      'overview presents quick actions and navigates to selected builder',
      (tester) async {
    final container = containerWithDashboardData();
    addTearDown(container.dispose);

    await tester.pumpWidget(UncontrolledProviderScope(
      container: container,
      child: const MaterialApp(home: Scaffold(body: DashboardScreen())),
    ));
    await tester.pumpAndSettle();

    expect(find.text('Build, connect and automate in one workspace.'),
        findsOneWidget);
    await tester.scrollUntilVisible(find.text('Quick actions'), 300,
        scrollable: find.byType(Scrollable).first);
    expect(find.text('Quick actions'), findsOneWidget);
    expect(find.text('Workspace connected'), findsOneWidget);
    await tester.scrollUntilVisible(
        find.byKey(const ValueKey('dashboard-action-mcp')), 240,
        scrollable: find.byType(Scrollable).first);
    expect(find.text('Connect MCP'), findsOneWidget);
    expect(find.text('Create a skill'), findsOneWidget);

    await tester.ensureVisible(find.byKey(const ValueKey('dashboard-action-mcp')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('dashboard-action-mcp')));
    await tester.pumpAndSettle();
    expect(container.read(selectedNavKeyProvider), 'mcp');

    await tester
        .ensureVisible(find.byKey(const ValueKey('dashboard-action-agents')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('dashboard-action-agents')));
    await tester.pumpAndSettle();
    expect(container.read(selectedNavKeyProvider), 'agents');
  });

  testWidgets('overview surfaces pending human tasks with a link to the inbox',
      (tester) async {
    final container = containerWithDashboardData();
    addTearDown(container.dispose);

    await tester.pumpWidget(UncontrolledProviderScope(
      container: container,
      child: const MaterialApp(home: Scaffold(body: DashboardScreen())),
    ));
    await tester.pumpAndSettle();

    await tester.scrollUntilVisible(find.text('Needs your attention'), 300,
        scrollable: find.byType(Scrollable).first);
    expect(find.text('Needs your attention'), findsOneWidget);
    expect(find.text('Review customer request'), findsOneWidget);
    await tester.tap(find.text('Open inbox'));
    await tester.pumpAndSettle();
    expect(container.read(selectedNavKeyProvider), 'tasks');
  });
}
