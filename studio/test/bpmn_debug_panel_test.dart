import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/data/api_client.dart';
import 'package:wayang_studio/data/run_events.dart';
import 'package:wayang_studio/data/wayang_repository.dart';
import 'package:wayang_studio/features/bpmn/debug_panel.dart';
import 'package:wayang_studio/features/runs/runs_screen.dart' show runDetailProvider, runEventsProvider;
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

  Future<ProviderContainer> open(WidgetTester tester) async {
    tester.view.physicalSize = const Size(1600, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final repository = WayangRepository(ApiClient(const ApiConfig(baseUrl: 'http://127.0.0.1:1')));
    await tester.pumpWidget(ProviderScope(
      overrides: [
        bpmnControllerProvider.overrideWith((ref) => BpmnController(repository, '')),
        bpmnDebugRunIdProvider.overrideWith((ref) => 'r1'),
        processRunsProvider('p').overrideWith((ref) async => const [run]),
        runDetailProvider('r1').overrideWith((ref) => Stream.value(run)),
        runEventsProvider('r1').overrideWith((ref) => const Stream<RunEventView>.empty()),
      ],
      child: const MaterialApp(home: Scaffold(body: Align(alignment: Alignment.bottomCenter, child: BpmnDebugPanel(processId: 'p')))),
    ));
    await tester.pump();
    await tester.pump();
    return ProviderScope.containerOf(tester.element(find.byType(BpmnDebugPanel)));
  }

  testWidgets('play walks the canvas highlight through the run one node at a time and stops at the end', (tester) async {
    final c = await open(tester);
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'}, reason: 'the whole path until play is pressed');

    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    expect(c.read(bpmnControllerProvider).highlight, {'start'});
    expect(find.byIcon(Icons.pause_rounded), findsOneWidget);

    await tester.pump(const Duration(milliseconds: 800));
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review'});
    await tester.pump(const Duration(milliseconds: 800));
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'});
    expect(find.byIcon(Icons.play_arrow_rounded), findsOneWidget, reason: 'playback ended, so the button offers play again');
  });

  testWidgets('pause holds the step, and stepping by hand also pauses', (tester) async {
    final c = await open(tester);
    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    await tester.tap(find.byKey(const ValueKey('debug-play'))); // now a pause button
    await tester.pump();
    await tester.pump(const Duration(seconds: 3));
    expect(c.read(bpmnControllerProvider).highlight, {'start'}, reason: 'paused: no further steps');

    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(find.byIcon(Icons.play_arrow_rounded), findsOneWidget);
    final held = c.read(bpmnControllerProvider).highlight;
    await tester.pump(const Duration(seconds: 3));
    expect(c.read(bpmnControllerProvider).highlight, held);
  });

  testWidgets('the speed button cycles and makes the steps come faster', (tester) async {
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
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'});
  });

  testWidgets('the current step shows what that node stored, and says so when it stored nothing', (tester) async {
    await open(tester);
    expect(find.byKey(const ValueKey('debug-node-output')), findsNothing, reason: 'whole path: no single node');
    await tester.tap(find.byTooltip('Next step')); // start
    await tester.pump();
    expect(find.byKey(const ValueKey('debug-node-no-output')), findsOneWidget);
    await tester.tap(find.byTooltip('Next step')); // review
    await tester.pump();
    expect(find.text('OUTPUT OF REVIEW'), findsOneWidget); // section labels are upper-cased
    expect(tester.widget<SelectableText>(find.byKey(const ValueKey('debug-node-output'))).data, contains('"verdict": "ok"'));
  });
}
