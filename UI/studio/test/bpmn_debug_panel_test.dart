import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_debug.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_debug_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_repository_provider.dart';
import 'package:wy_bpmn_plugin/provider/debug_provider.dart';
import 'package:wy_bpmn_plugin/widgets/debug_panel.dart';

import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';

class _FakeRepository implements BpmnRepositoryPort {
  @override
  Future<BpmnDiagram> loadDiagram(String id) async => BpmnDiagram(id: id);
  @override
  Future<BpmnDiagram> saveDiagram(BpmnDiagram diagram) async => diagram;
  @override
  Future<List<BpmnDiagnostic>> validateDiagram(BpmnDiagram diagram) async => const [];
  @override
  Future<int> publishDiagram(String id) async => 1;
  @override
  Future<String> exportBpmn(String id) async => '<definitions />';
}

class _DebugPort implements BpmnDebugPort {
  _DebugPort({this.testResult});
  final BpmnTestRunResult? testResult;

  static const _run = BpmnRunSummary(
    id: 'r1',
    processId: 'p',
    version: 1,
    status: BpmnRunStatus.completed,
  );

  static const _snapshot = BpmnRunSnapshot(
    id: 'r1',
    processId: 'p',
    version: 1,
    status: BpmnRunStatus.completed,
    executedNodes: ['start', 'review', 'end'],
    variables: {'amount': 5, 'review.verdict': 'ok'},
  );

  @override
  Future<List<BpmnRunSummary>> listRuns(String processId, {int limit = 20}) async => const [_run];

  @override
  Future<BpmnRunSnapshot> getRun(String runId) async => _snapshot;

  @override
  Stream<BpmnRunEvent> watchRunEvents(String runId) => const Stream.empty();

  @override
  Future<BpmnTestRunResult> testRun(BpmnTestRunRequest request) async =>
      testResult ?? BpmnTestRunResult(
        processId: request.processId,
        status: 'COMPLETED',
        steps: const [
          BpmnTestStep(nodeId: 'start', outcome: 'COMPLETED'),
          BpmnTestStep(nodeId: 'review', outcome: 'COMPLETED',
              outputs: {'verdict': 'mocked-ok'}),
        ],
        variables: const {'amount': 5},
        calls: const [
          BpmnMockCall(kind: 'connector', name: 'slack',
              config: {'botToken': '<secret:SLACK>'}, inputs: {'text': 'hi'}),
        ],
        notes: const ['Ran the drafts of this project.'],
      );
}

void main() {
  Future<ProviderContainer> open(WidgetTester tester, {bool test = false}) async {
    tester.view.physicalSize = const Size(1600, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final debugPort = _DebugPort(
      testResult: test
          ? const BpmnTestRunResult(
              processId: 'p',
              status: 'COMPLETED',
              steps: [
                BpmnTestStep(nodeId: 'start', outcome: 'COMPLETED'),
                BpmnTestStep(nodeId: 'review', outcome: 'COMPLETED',
                    outputs: {'verdict': 'mocked-ok'}),
              ],
              variables: {'amount': 5},
              calls: [
                BpmnMockCall(kind: 'connector', name: 'slack',
                    config: {'botToken': '<secret:SLACK>'}, inputs: {'text': 'hi'}),
              ],
              notes: ['Ran the drafts of this project.'],
            )
          : null,
    );
    await tester.pumpWidget(ProviderScope(
      overrides: [
        bpmnRepositoryPortProvider.overrideWithValue(_FakeRepository()),
        bpmnDebugPortProvider.overrideWithValue(debugPort),
        bpmnControllerProvider.overrideWith(
          (ref) => BpmnController(ref.watch(bpmnRepositoryPortProvider), ''),
        ),
        bpmnDebugRunIdProvider.overrideWith((ref) => 'r1'),
        if (test)
          bpmnTestRunProvider.overrideWith((ref) => debugPort.testResult),
      ],
      child: const MaterialApp(
        home: Scaffold(
          body: Align(
            alignment: Alignment.bottomCenter,
            child: BpmnDebugPanel(processId: 'p'),
          ),
        ),
      ),
    ));
    await tester.pump();
    await tester.pump();
    return ProviderScope.containerOf(tester.element(find.byType(BpmnDebugPanel)));
  }

  testWidgets('play walks the canvas highlight through the run one node at a time and stops at the end',
      (tester) async {
    final c = await open(tester);
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'});
    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    expect(c.read(bpmnControllerProvider).highlight, {'start'});
    expect(find.byIcon(Icons.pause_rounded), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 800));
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review'});
    await tester.pump(const Duration(milliseconds: 800));
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'});
    expect(find.byIcon(Icons.play_arrow_rounded), findsOneWidget);
  });

  testWidgets('pause holds the step, and stepping by hand also pauses', (tester) async {
    final c = await open(tester);
    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    await tester.pump(const Duration(seconds: 3));
    expect(c.read(bpmnControllerProvider).highlight, {'start'});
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
    await tester.tap(find.byKey(const ValueKey('debug-speed')));
    await tester.pump();
    expect(find.text('2×'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('debug-play')));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review'});
    await tester.pump(const Duration(milliseconds: 400));
    expect(c.read(bpmnControllerProvider).highlight, {'start', 'review', 'end'});
  });

  testWidgets('debug dock sections show events and variables', (tester) async {
    await open(tester);
    expect(find.text('LIVE EVENTS (CLICK A NODE TO SELECT IT)'), findsOneWidget);
    expect(find.text('ALL VARIABLES'), findsOneWidget);
  });

  testWidgets('current step shows what the node stored', (tester) async {
    await open(tester);
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(find.byKey(const ValueKey('debug-node-no-output')), findsOneWidget);
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(find.text('OUTPUT OF REVIEW'), findsOneWidget);
    expect(
      tester.widget<SelectableText>(find.byKey(const ValueKey('debug-node-output'))).data,
      contains('"verdict": "ok"'),
    );
  });

  testWidgets('test run is marked as ephemeral and shows mock responses', (tester) async {
    final c = await open(tester, test: true);
    expect(find.text('Test run · not stored'), findsOneWidget);
    expect(find.text('ANSWERED BY MOCKS'), findsOneWidget);
    expect(find.text('Back to runs'), findsOneWidget);
    expect(find.byTooltip('Refresh runs'), findsNothing);
    expect(find.textContaining('<secret:SLACK>'), findsOneWidget);
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(c.read(bpmnControllerProvider).highlight, contains('review'));
    expect(
      tester.widget<SelectableText>(find.byKey(const ValueKey('debug-node-output'))).data,
      contains('mocked-ok'),
    );
  });

  testWidgets('Back to runs leaves the test run and returns to the run picker', (tester) async {
    final c = await open(tester, test: true);
    await tester.tap(find.byKey(const ValueKey('debug-back-to-runs')));
    await tester.pump();
    expect(c.read(bpmnTestRunProvider), isNull);
    expect(find.text('Test run · not stored'), findsNothing);
    expect(find.byTooltip('Refresh runs'), findsOneWidget);
  });
}
