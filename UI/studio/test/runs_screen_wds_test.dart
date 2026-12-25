import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wds/wds.dart';
import 'package:wayang_studio/features/runs/run_events.dart';
import 'package:wayang_studio/features/studio/studio_modes.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wayang_studio/providers/definition_provider.dart';
import 'package:wayang_studio/providers/navigation_provider.dart';
import 'package:wayang_studio/providers/run_provider.dart' show startRunRequestProvider;
import 'package:wayang_studio/features/studio/studio_provider.dart';
import 'package:wayang_studio/features/runs/runs_screen.dart';
import 'package:wayang_studio/features/runs/core/run_view.dart';

void main() {
  testWidgets('Runs uses WDS page, filters and empty state', (tester) async {
    await tester.pumpWidget(ProviderScope(
      overrides: [
        runsProvider.overrideWith((ref) async => <RunView>[]),
      ],
      child: const MaterialApp(home: Scaffold(body: RunsScreen())),
    ));
    await tester.pumpAndSettle();

    expect(find.byType(WdsPageHeader), findsOneWidget);
    expect(find.byType(WdsFilterToolbar), findsOneWidget);
    expect(find.byType(WdsSearchField), findsOneWidget);
    expect(
        find.byType(WdsButton),
        findsNWidgets(
            2)); // the header action and the empty state's "open the process designer"
    expect(find.byType(WdsEmptyState), findsOneWidget);
  });

  testWidgets(
      'the empty Runs screen points to the process designer and says how the mode takes part',
      (tester) async {
    await tester.pumpWidget(ProviderScope(
      overrides: [
        runsProvider.overrideWith((ref) async => <RunView>[]),
        studioModeProvider.overrideWith((ref) => StudioMode.agent),
      ],
      child: const MaterialApp(home: Scaffold(body: RunsScreen())),
    ));
    await tester.pumpAndSettle();
    expect(find.textContaining('agent task'), findsOneWidget);
    final c =
        ProviderScope.containerOf(tester.element(find.byType(RunsScreen)));

    await tester.tap(find.byKey(const ValueKey('runs-open-designer')));
    await tester.pump();
    expect(c.read(selectedNavKeyProvider), 'bpmn');
    expect(c.read(studioModeProvider), StudioMode.all,
        reason:
            'Agent builder hides the designer, so opening it widens the mode');
  });
  testWidgets(
      'a start request from the designer opens the start dialog with that process chosen, once',
      (tester) async {
    tester.view.physicalSize = const Size(1600, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(ProviderScope(
      overrides: [
        runsProvider.overrideWith((ref) async => <RunView>[]),
        definitionsProvider(DefinitionKind.process)
            .overrideWith((ref) async => const [
                  DefinitionSummary(
                      kind: DefinitionKind.process,
                      id: 'first',
                      name: 'First',
                      hasDraft: false,
                      latestVersion: 1),
                  DefinitionSummary(
                      kind: DefinitionKind.process,
                      id: 'orders',
                      name: 'Orders',
                      hasDraft: false,
                      latestVersion: 3),
                  DefinitionSummary(
                      kind: DefinitionKind.process,
                      id: 'draft-only',
                      name: 'Draft',
                      hasDraft: true,
                      latestVersion: 0),
                ]),
        startRunRequestProvider.overrideWith((ref) => 'orders'),
      ],
      child: const MaterialApp(home: Scaffold(body: RunsScreen())),
    ));
    await tester.pumpAndSettle();
    expect(find.text('Start a run'), findsOneWidget,
        reason: 'the dialog title');
    expect(find.text('Orders (v3)'), findsOneWidget,
        reason: 'the chosen process is the selected item');
    expect(find.text('First (v1)'), findsNothing,
        reason: 'only the selected item shows while the menu is closed');
    expect(find.text('Draft (v0)'), findsNothing);
    final c =
        ProviderScope.containerOf(tester.element(find.byType(RunsScreen)));
    expect(c.read(startRunRequestProvider), isNull,
        reason: 'consumed, so it does not reopen');
  });
  testWidgets('selected run renders the shared event timeline', (tester) async {
    final run = RunView(
      id: 'r1',
      processId: 'orders',
      version: 2,
      status: RunStatus.running,
      executedNodes: const ['validate', 'charge'],
    );
    // The detail is a lazy ListView and the event log sits below the run's other sections: a tall surface builds it.
    tester.view.physicalSize = const Size(1600, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(ProviderScope(
      overrides: [
        runsProvider.overrideWith((ref) async => [run]),
        selectedRunIdProvider.overrideWith((ref) => 'r1'),
        runDetailProvider('r1').overrideWith((ref) => Stream.value(run)),
        runEventsProvider('r1').overrideWith((ref) => Stream.value(
              RunEventView(
                type: 'NODE_STARTED',
                runId: 'r1',
                nodeId: 'charge',
                time: DateTime(2026, 11, 28, 10, 30),
              ),
            )),
      ],
      child: const MaterialApp(home: Scaffold(body: RunsScreen())),
    ));
    // The run list, the run detail and the event stream are three separate async providers; each needs a frame to deliver.
    // (pumpAndSettle is avoided: the live panel may keep timers running.)
    for (var i = 0; i < 10; i++) {
      await tester.pump(const Duration(milliseconds: 50));
    }

    expect(find.byType(WdsSurface), findsWidgets);
    expect(find.byType(WdsExecutionStatusIndicator), findsWidgets);
    expect(find.byType(WdsExecutionTimeline), findsOneWidget);
    expect(find.text('NODE_STARTED'), findsOneWidget);
    expect(find.text('charge'), findsWidgets);
  });
}
