import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_debug.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_debug_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_repository_provider.dart';
import 'package:wy_bpmn_plugin/provider/debug_provider.dart';
import 'package:wy_bpmn_plugin/widgets/debug_panel.dart';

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

class _FakeDebugPort implements BpmnDebugPort {
  _FakeDebugPort({this.testResult});
  final BpmnTestRunResult? testResult;

  static const _run = BpmnRunSnapshot(
    id: 'r1',
    processId: 'p',
    version: 1,
    status: BpmnRunStatus.completed,
    executedNodes: ['start', 'review', 'end'],
    variables: {'amount': 5, 'review.verdict': 'ok'},
  );

  @override
  Future<List<BpmnRunSummary>> listRuns(String processId, {int limit = 20}) async => const [
    BpmnRunSummary(id: 'r1', processId: 'p', version: 1, status: BpmnRunStatus.completed),
  ];
  @override
  Future<BpmnRunSnapshot> getRun(String runId) async => _run;
  @override
  Stream<BpmnRunEvent> watchRunEvents(String runId) => const Stream.empty();
  @override
  Future<BpmnTestRunResult> testRun(BpmnTestRunRequest request) async =>
      testResult ?? const BpmnTestRunResult(processId: 'p', status: 'COMPLETED');
}

void main() {
  Future<ProviderContainer> open(WidgetTester tester, {BpmnTestRunResult? test}) async {
    tester.view.physicalSize = const Size(1600, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(ProviderScope(
      overrides: [
        bpmnRepositoryPortProvider.overrideWith((ref) => _FakeRepository()),
        bpmnDebugPortProvider.overrideWith((ref) => _FakeDebugPort(testResult: test)),
        bpmnControllerProvider.overrideWith((ref) => BpmnController(_FakeRepository(), '')),
        bpmnDebugRunIdProvider.overrideWith((ref, processId) => 'r1'),
        if (test != null)
          bpmnTestRunProvider.overrideWith((ref, processId) => test),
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

  testWidgets('play walks the canvas highlight through the run one node at a time and stops at the end', (tester) async {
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

  testWidgets('debug dock sections use the shared WDS panel label', (tester) async {
    await open(tester);
    expect(find.text('LIVE EVENTS (CLICK A NODE TO SELECT IT)'), findsOneWidget);
    expect(find.text('ALL VARIABLES'), findsOneWidget);
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(find.text('OUTPUT OF START'), findsOneWidget);
  });

  testWidgets('the current step shows what that node stored, and says so when it stored nothing', (tester) async {
    await open(tester);
    expect(find.byKey(const ValueKey('debug-node-output')), findsNothing);
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(find.byKey(const ValueKey('debug-node-no-output')), findsOneWidget);
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(find.text('OUTPUT OF REVIEW'), findsOneWidget);
    expect(tester.widget<SelectableText>(find.byKey(const ValueKey('debug-node-output'))).data, contains('"verdict": "ok"'));
  });

  const testRun = BpmnTestRunResult(
    processId: 'p',
    status: 'COMPLETED',
    steps: [
      BpmnTestStep(nodeId: 'start', outcome: 'COMPLETED'),
      BpmnTestStep(nodeId: 'review', outcome: 'COMPLETED', outputs: {'verdict': 'mocked-ok'}),
    ],
    variables: {'amount': 5},
    calls: [
      BpmnMockCall(
        kind: 'connector',
        name: 'slack',
        config: {'botToken': '<secret:SLACK>'},
        inputs: {'text': 'hi'},
      ),
    ],
    notes: ['Ran the drafts of this project.'],
  );

  testWidgets('a test run opens in the dock labelled as not stored, with the same stepping and what the mocks answered', (tester) async {
    final c = await open(tester, test: testRun);
    expect(find.text('Test run · not stored'), findsOneWidget);
    expect(find.text('ANSWERED BY MOCKS'), findsOneWidget);
    expect(find.text('Back to runs'), findsOneWidget);
    expect(find.byTooltip('Refresh runs'), findsNothing);
    expect(find.byWidgetPredicate((w) => w is SelectableText && (w.data ?? '').contains('connector slack')), findsOneWidget);
    expect(find.byWidgetPredicate((w) => w is SelectableText && (w.data ?? '').contains('<secret:SLACK>')), findsOneWidget);
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    await tester.tap(find.byTooltip('Next step'));
    await tester.pump();
    expect(c.read(bpmnControllerProvider).highlight, contains('review'));
    expect(tester.widget<SelectableText>(find.byKey(const ValueKey('debug-node-output'))).data, contains('mocked-ok'));
  });

  testWidgets('Back to runs leaves the test run and returns to the run picker', (tester) async {
    final c = await open(tester, test: testRun);
    await tester.tap(find.byKey(const ValueKey('debug-back-to-runs')));
    await tester.pump();
    expect(c.read(bpmnTestRunProvider('p')), isNull);
    expect(find.text('Test run · not stored'), findsNothing);
    expect(find.byTooltip('Refresh runs'), findsOneWidget);
  });
}
