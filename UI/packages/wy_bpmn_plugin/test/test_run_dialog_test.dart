import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn_debug.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_debug_provider.dart';
import 'package:wy_bpmn_plugin/provider/debug_provider.dart';
import 'package:wy_bpmn_plugin/test_run_dialog.dart';

class _DebugPort implements BpmnDebugPort {
  _DebugPort({this.fail = false});
  final bool fail;
  final requests = <BpmnTestRunRequest>[];

  @override
  Future<BpmnTestRunResult> testRun(BpmnTestRunRequest request) async {
    requests.add(request);
    if (fail) throw const BpmnDebugException('boom');
    return BpmnTestRunResult(
      processId: request.processId,
      status: 'COMPLETED',
      steps: const [BpmnTestStep(nodeId: 's', outcome: 'COMPLETED')],
    );
  }

  @override
  Future<List<BpmnRunSummary>> listRuns(String processId, {int limit = 20}) async => [];

  @override
  Future<BpmnRunSnapshot> getRun(String runId) => throw UnimplementedError();

  @override
  Stream<BpmnRunEvent> watchRunEvents(String runId) => const Stream.empty();
}

void main() {
  Future<(ProviderContainer, _DebugPort)> open(WidgetTester tester,
      {bool fail = false}) async {
    final port = _DebugPort(fail: fail);
    await tester.pumpWidget(ProviderScope(
      overrides: [bpmnDebugPortProvider.overrideWithValue(port)],
      child: MaterialApp(
        home: Scaffold(
          body: Builder(
            builder: (context) => TextButton(
              onPressed: () => showTestRunDialog(context, processId: 'orders'),
              child: const Text('open'),
            ),
          ),
        ),
      ),
    ));
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    return (ProviderScope.containerOf(tester.element(find.byType(Scaffold))), port);
  }

  testWidgets('invalid JSON is shown beside its field and is not submitted',
      (tester) async {
    final (container, port) = await open(tester);
    await tester.enterText(find.byKey(const ValueKey('test-run-input')), '{"amount": ');
    await tester.tap(find.byKey(const ValueKey('test-run-go')));
    await tester.pump();
    expect(find.text('Not valid JSON object'), findsOneWidget);
    expect(port.requests, isEmpty);
    expect(container.read(bpmnTestRunProvider), isNull);
  });

  testWidgets('valid request passes input and mocks through the capability port',
      (tester) async {
    final (container, port) = await open(tester);
    await tester.enterText(find.byKey(const ValueKey('test-run-input')), '{"amount": 1200}');
    await tester.enterText(find.byKey(const ValueKey('test-run-connectors')), '{"slack": {"ok": true}}');
    await tester.tap(find.byKey(const ValueKey('test-run-go')));
    await tester.pumpAndSettle();

    final request = port.requests.single;
    expect(request.processId, 'orders');
    expect(request.input, {'amount': 1200});
    expect(request.connectors, {'slack': {'ok': true}});
    expect(request.waits, isEmpty);
    expect(container.read(bpmnTestRunProvider)!.status, 'COMPLETED');
    expect(container.read(bpmnDebugOpenProvider), isTrue);
    expect(find.byType(AlertDialog), findsNothing);
  });

  testWidgets('host failure remains visible in the dialog', (tester) async {
    final (container, _) = await open(tester, fail: true);
    await tester.tap(find.byKey(const ValueKey('test-run-go')));
    await tester.pumpAndSettle();
    expect(find.byType(AlertDialog), findsOneWidget);
    expect(find.text('boom'), findsOneWidget);
    expect(container.read(bpmnTestRunProvider), isNull);
  });
}
