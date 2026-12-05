import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/design_system/wds.dart';
import 'package:wayang_studio/features/mapper/mapper_screen.dart';
import 'package:wayang_studio/providers/app_providers.dart';

class _FakeRepo extends WayangRepository {
  _FakeRepo()
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));

  final requests = <Map<String, dynamic>>[];
  final pending = <Completer<Map<String, dynamic>>>[];
  var hold = false; // when true, answers wait for the test to complete them

  @override
  Future<Map<String, dynamic>> previewMapper(Map<String, dynamic> request) {
    requests.add(request);
    if (hold)
      return (pending..add(Completer<Map<String, dynamic>>())).last.future;
    return Future.value({
      'result': {'tier': 'platinum'}
    });
  }
}

Finder get _runButton => find.byWidgetPredicate(
    (w) => w is WdsButton && w.icon == Icons.play_arrow_rounded);

Future<_FakeRepo> _open(WidgetTester tester) async {
  tester.view.physicalSize = const Size(1800, 1200);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  final repo = _FakeRepo();
  await tester.pumpWidget(ProviderScope(
    overrides: [repositoryProvider.overrideWithValue(repo)],
    child: const MaterialApp(home: Scaffold(body: MapperScreen())),
  ));
  await tester.pumpAndSettle();
  // Work in the plain JSON editor for the spec.
  await tester.tap(find.text('JSON'));
  await tester.pumpAndSettle();
  return repo;
}

/// The expanding editors, in pane order: spec, then variables.
Finder get _editors =>
    find.byWidgetPredicate((w) => w is TextField && w.expands);

void main() {
  testWidgets(
      'Run sends the spec, the variables and omitNull, and shows the result',
      (tester) async {
    final repo = await _open(tester);
    await tester.tap(find.widgetWithText(FilterChip, 'Omit nulls'));
    await tester.pumpAndSettle();
    repo.requests.clear();

    await tester.tap(_runButton);
    await tester.pumpAndSettle();
    expect(repo.requests, hasLength(1));
    expect((repo.requests.single['spec'] as Map).keys,
        containsAll(['tier', 'ok', 'greeting']));
    expect((repo.requests.single['vars'] as Map)['customer'], {'name': 'Ada'});
    expect(repo.requests.single['omitNull'], isTrue);
    expect(find.textContaining('platinum'), findsOneWidget);
  });

  testWidgets('invalid JSON is reported without a request', (tester) async {
    final repo = await _open(tester);
    repo.requests.clear();
    await tester.enterText(_editors.first, '{"a": ');
    await tester.tap(_runButton);
    await tester.pumpAndSettle();
    expect(find.textContaining('Not valid JSON'), findsOneWidget);
    expect(repo.requests, isEmpty);
  });

  testWidgets(
      'an older answer is dropped, and an invalid edit does not leave Run stuck busy',
      (tester) async {
    final repo = await _open(tester);
    repo.hold = true;
    repo.requests.clear();

    await tester.tap(_runButton);
    await tester.pump();
    expect(tester.widget<WdsButton>(_runButton).onPressed, isNull,
        reason: 'busy while the request is out');

    // While it is out, the spec is edited into invalid JSON (the debounced run notices).
    await tester.enterText(_editors.first, '{"a": ');
    await tester.pump(const Duration(milliseconds: 700));
    expect(find.textContaining('Not valid JSON'), findsOneWidget);
    expect(tester.widget<WdsButton>(_runButton).onPressed, isNotNull,
        reason: 'Run must not stay disabled');

    // The first request now answers: it is stale and must not replace the error.
    repo.pending.first.complete({
      'result': {'tier': 'stale'}
    });
    await tester.pumpAndSettle();
    expect(find.textContaining('Not valid JSON'), findsOneWidget);
    expect(find.textContaining('stale'), findsNothing);
  });
}
