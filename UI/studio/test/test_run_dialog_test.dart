import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/runs/test_run.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/features/bpmn/debug_panel.dart'
    show bpmnDebugOpenProvider, bpmnTestRunProvider;
import 'package:wayang_studio/features/bpmn/test_run_dialog.dart';
import 'package:wayang_studio/providers/app_providers.dart';

class _Repo extends WayangRepository {
  _Repo({this.fail = false})
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));
  final bool fail;
  final bodies = <Map<String, dynamic>>[];

  @override
  Future<TestRunResult> testRun(Map<String, dynamic> body) async {
    bodies.add(body);
    if (fail) throw StateError('boom');
    return TestRunResult.fromJson({
      'processId': body['processId'],
      'status': 'COMPLETED',
      'steps': [
        {'nodeId': 's', 'outcome': 'COMPLETED', 'outputs': {}},
      ],
    });
  }
}

void main() {
  Future<(ProviderContainer, _Repo)> open(WidgetTester tester,
      {bool fail = false}) async {
    final repo = _Repo(fail: fail);
    await tester.pumpWidget(ProviderScope(
      overrides: [repositoryProvider.overrideWithValue(repo)],
      child: MaterialApp(
        home: Scaffold(
          body: Builder(
            builder: (context) => TextButton(
                onPressed: () =>
                    showTestRunDialog(context, processId: 'orders'),
                child: const Text('open')),
          ),
        ),
      ),
    ));
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    return (
      ProviderScope.containerOf(tester.element(find.byType(Scaffold))),
      repo
    );
  }

  testWidgets('bad JSON is explained next to the field and nothing is sent',
      (tester) async {
    final (c, repo) = await open(tester);
    await tester.enterText(
        find.byKey(const ValueKey('test-run-input')), '{"amount": ');
    await tester.tap(find.byKey(const ValueKey('test-run-go')));
    await tester.pump();
    expect(find.textContaining('Not valid JSON'), findsOneWidget);
    expect(repo.bodies, isEmpty);
    expect(c.read(bpmnTestRunProvider), isNull);
  });

  testWidgets(
      'a good request sends the typed input and mocks, then opens the result in the dock',
      (tester) async {
    final (c, repo) = await open(tester);
    await tester.enterText(
        find.byKey(const ValueKey('test-run-input')), '{"amount": 1200}');
    await tester.enterText(find.byKey(const ValueKey('test-run-connectors')),
        '{"slack": {"ok": true}}');
    await tester.tap(find.byKey(const ValueKey('test-run-go')));
    await tester.pumpAndSettle();
    expect(repo.bodies.single['processId'], 'orders');
    expect(repo.bodies.single['input'], {'amount': 1200});
    expect(repo.bodies.single['connectors'], {
      'slack': {'ok': true}
    });
    expect(repo.bodies.single.containsKey('waits'), isFalse);
    expect(c.read(bpmnTestRunProvider)!.status, 'COMPLETED');
    expect(c.read(bpmnDebugOpenProvider), isTrue);
    expect(find.byType(AlertDialog), findsNothing, reason: 'the dialog closed');
  });

  testWidgets(
      'a server refusal stays in the dialog as text and the dock is left alone',
      (tester) async {
    final (c, _) = await open(tester, fail: true);
    await tester.tap(find.byKey(const ValueKey('test-run-go')));
    await tester.pumpAndSettle();
    expect(find.byType(AlertDialog), findsOneWidget);
    expect(find.textContaining('boom'), findsOneWidget);
    expect(c.read(bpmnTestRunProvider), isNull);
  });
}
