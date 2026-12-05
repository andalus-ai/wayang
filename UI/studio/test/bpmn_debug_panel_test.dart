import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/runs/run_events.dart';
import 'package:wayang_studio/features/runs/test_run.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/features/bpmn/debug_panel.dart';
import 'package:wayang_studio/features/runs/runs_screen.dart'
    show runDetailProvider, runEventsProvider;
import 'package:wayang_studio/models/wayang.dart';
import 'package:wayang_studio/providers/bpmn_provider.dart';

void main() {
  const run = RunView(
    id: 'r1',
    processId: 'p',
    version: 1,
    status: RunStatus.completed,
    executedNodes: ['start', 'review', 'end'],
    variables: {'amount': 5, 'review.verdict': 'ok'},
  );

  Future<ProviderContainer> open(WidgetTester tester,
      {TestRunResult? test}) async {
    tester.view.physicalSize = const Size(1600, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final repository = WayangRepository(
        ApiClient(const ApiConfig(baseUrl: 'http://127.0.0.1:1')));
    await tester.pumpWidget(ProviderScope(
      overrides: [
        bpmnControllerProvider
            .overrideWith((ref) => BpmnController(repository, '')),
        bpmnDebugRunIdProvider.overrideWith((ref) => 'r1'),
        if (test != null) bpmnTestRunProvider.overrideWith((ref) => test),
        processRunsProvider('p').overrideWith((ref) async => const [run]),
        runDetailProvider('r1').overrideWith((ref) => Stream.value(run)),
        runEventsProvider('r1')
            .overrideWith((ref) => const Stream<RunEventView>.empty()),
      ],
      child: const MaterialApp(
          home: Scaffold(
              body: Align(
                  alignment: Alignment.bottomCenter,
                  child: BpmnDebugPanel(processId: 'p')))),
    ));
    await tester.pump();
    await tester.pump();
    return ProviderScope.containerOf(
        tester.element(find.byType(BpmnDebugPanel)));
  }

  testWidgets(
      'play walks the canvas highlight through the run one node at a time and stops at the end',
      (tester) async {
    final c = await open(tester);
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'},
        reason: 'the whole path until play is pressed');

    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    expect(c.read(bpmnControllerProvider).highlight, {'start'});
    expect(find.byIcon(Icons.pause_rounded), findsOneWidget);

    await tester.pump(const Duration(milliseconds: 800));
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review'});
    await tester.pump(const Duration(milliseconds: 800));
    expect(
        c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'});
    expect(find.byIcon(Icons.play_arrow_rounded), findsOneWidget,
        reason: 'playback ended, so the button offers play again');
  });

  testWidgets('pause holds the step, and stepping by hand also pauses',
      (tester) async {
    final c = await open(tester);
    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    await tester
        .tap(find.byKey(const ValueKey('debug-play'))); // now a pause button
    await tester.pump();
    await tester.pump(const Duration(seconds: 3));
    expect(c.read(bpmnControllerProvider).highlight, {'start'},
        reason: 'paused: no further steps');

    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(find.byIcon(Icons.play_arrow_rounded), findsOneWidget);
    final held = c.read(bpmnControllerProvider).highlight;
    await tester.pump(const Duration(seconds: 3));
    expect(c.read(bpmnControllerProvider).highlight, held);
  });

  testWidgets('the speed button cycles and makes the steps come faster',
      (tester) async {
    final c = await open(tester);
    expect(find.text('1×'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('debug-speed'))); // 2×
    await tester.pump();
    expect(find.text('2×'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review'});
    await tester.pump(const Duration(milliseconds: 400));
    expect(
        c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'});
  });

  testWidgets('debug dock sections use the shared WDS panel label',
      (tester) async {
    await open(tester);
    expect(
        find.text('LIVE EVENTS (CLICK A NODE TO SELECT IT)'), findsOneWidget);
    expect(find.text('ALL VARIABLES'), findsOneWidget);

    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(find.text('OUTPUT OF START'), findsOneWidget);
  });

  testWidgets(
      'the current step shows what that node stored, and says so when it stored nothing',
      (tester) async {
    await open(tester);
    expect(find.byKey(const ValueKey('debug-node-output')), findsNothing,
        reason: 'whole path: no single node');
    await tester.tap(find.byTooltip('Next step')); // start
    await tester.pump();
    expect(find.byKey(const ValueKey('debug-node-no-output')), findsOneWidget);
    await tester.tap(find.byTooltip('Next step')); // review
    await tester.pump();
    expect(find.text('OUTPUT OF REVIEW'),
        findsOneWidget); // section labels are upper-cased
    expect(
        tester
            .widget<SelectableText>(
                find.byKey(const ValueKey('debug-node-output')))
            .data,
        contains('"verdict": "ok"'));
  });

  final testRun = TestRunResult.fromJson({
    'processId': 'p',
    'status': 'COMPLETED',
    'steps': [
      {'nodeId': 'start', 'outcome': 'COMPLETED', 'outputs': {}},
      {
        'nodeId': 'review',
        'outcome': 'COMPLETED',
        'outputs': {'verdict': 'mocked-ok'}
      },
    ],
    'variables': {'amount': 5},
    'calls': [
      {
        'kind': 'connector',
        'name': 'slack',
        'config': {'botToken': '<secret:SLACK>'},
        'inputs': {'text': 'hi'}
      },
    ],
    'notes': ['Ran the drafts of this project.'],
  });

  testWidgets(
      'a test run opens in the dock labelled as not stored, with the same stepping and what the mocks answered',
      (tester) async {
    final c = await open(tester, test: testRun);
    expect(find.text('Test run · not stored'), findsOneWidget);
    expect(find.text('ANSWERED BY MOCKS'), findsOneWidget);
    expect(find.text('Back to runs'), findsOneWidget);
    expect(find.byTooltip('Refresh runs'), findsNothing,
        reason: 'real runs are not what this view is about');
    expect(
        find.byWidgetPredicate((w) =>
            w is SelectableText && (w.data ?? '').contains('connector slack')),
        findsOneWidget,
        reason: 'the call a mock answered');
    expect(
        find.byWidgetPredicate((w) =>
            w is SelectableText && (w.data ?? '').contains('<secret:SLACK>')),
        findsOneWidget,
        reason: 'only the placeholder, never a value');

    await tester.tap(find.byTooltip('Next step')); // start
    await tester.pump();
    await tester.tap(find.byTooltip('Next step')); // review
    await tester.pump();
    expect(c.read(bpmnControllerProvider).highlight, contains('review'));
    expect(
        tester
            .widget<SelectableText>(
                find.byKey(const ValueKey('debug-node-output')))
            .data,
        contains('mocked-ok'));
  });

  testWidgets('Back to runs leaves the test run and returns to the run picker',
      (tester) async {
    final c = await open(tester, test: testRun);
    await tester.tap(find.byKey(const ValueKey('debug-back-to-runs')));
    await tester.pump();
    expect(c.read(bpmnTestRunProvider), isNull);
    expect(find.text('Test run · not stored'), findsNothing);
    expect(find.byTooltip('Refresh runs'), findsOneWidget);
  });
}
