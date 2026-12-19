import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import '../../packages/wy_feedback_plugin/lib/feedback/feedback_model.dart';
import 'package:wy_feedback_plugin/feedback/feedback_dialog.dart';
import 'package:wy_feedback_plugin/feedback/feedback_host.dart';
import 'package:wy_feedback_plugin/feedback/feedback_screen.dart';
import 'package:wds/wds.dart';

class _FakeFeedbackHost implements FeedbackHost {
  _FakeFeedbackHost(this.items);

  final List<FeedbackItem> items;

  @override
  String? get activeSection => 'feedback';

  @override
  String get apiBaseUrl => 'http://localhost:0';

  @override
  void clearCapturedError() {}
  final sent = <Map<String, dynamic>>[];

  @override
  Future<List<FeedbackItem>> listFeedback(
          {String? kind, int limit = 100, String? before}) async =>
      [
        for (final i in items)
          if (kind == null || i.kind == kind) i
      ];

  @override
  Future<String> exportFeedbackCsv({String? kind}) async => '';

  @override
  Future<FeedbackSummary> feedbackSummary() async => const FeedbackSummary(
      open: 0, openByKind: {}, up: 0, down: 0, sampled: false);

  @override
  Future<void> setFeedbackStatus(String id, {required bool done}) async {}

  @override
  Future<Map<String, dynamic>> sendFeedback(
      Map<String, dynamic> request) async {
    sent.add(request);
    return {};
  }
}

FeedbackItem _item(String id, String msg, {String status = 'open'}) =>
    FeedbackItem(
        id: id,
        time: null,
        user: 'ann',
        kind: 'bug',
        rating: null,
        message: msg,
        status: status,
        context: const {});

Future<void> _pump(WidgetTester tester, _FakeFeedbackHost host, Widget body) async {
  // The default 800x600 test surface is narrower than any desktop window the screen is built for.
  tester.view.physicalSize = const Size(1600, 1200);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  await tester.pumpWidget(ProviderScope(
    overrides: [feedbackHostProvider.overrideWithValue(host)],
    child: MaterialApp(home: Scaffold(body: body)),
  ));
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('search and Hide done narrow the list', (tester) async {
    final host = _FakeFeedbackHost([
      _item('1', 'Save button broken'),
      _item('2', 'Crash on run'),
      _item('3', 'Old crash', status: 'done')
    ]);
    await _pump(tester, host, const FeedbackScreen());
    expect(find.byType(WdsPageHeader), findsOneWidget);
    expect(find.byType(WdsFilterToolbar), findsOneWidget);
    expect(find.byType(WdsSearchField), findsOneWidget);
    expect(find.byType(WdsSurface), findsNWidgets(3));
    expect(find.text('Save button broken'), findsOneWidget);
    expect(find.text('Old crash'), findsOneWidget);

    await tester.enterText(find.byType(TextField), 'crash');
    await tester.pumpAndSettle();
    expect(find.text('Save button broken'), findsNothing);
    expect(find.text('Crash on run'), findsOneWidget);

    await tester.tap(find.text('Hide done'));
    await tester.pumpAndSettle();
    expect(find.text('Old crash'), findsNothing);

    await tester.enterText(find.byType(TextField), 'zzz');
    await tester.pumpAndSettle();
    expect(find.text('Nothing matches'), findsOneWidget);
  });

  testWidgets(
      'Cancel asks before throwing away typed text, and not when nothing was typed',
      (tester) async {
    final host = _FakeFeedbackHost([]);
    await _pump(
      tester,
      host,
      Builder(
          builder: (context) => TextButton(
              onPressed: () => showFeedbackDialog(context),
              child: const Text('open'))),
    );

    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Cancel'));
    await tester.pumpAndSettle();
    expect(find.text('Send feedback'), findsNothing,
        reason: 'nothing typed: closes at once');

    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), 'something I wrote');
    await tester.tap(find.text('Cancel'));
    await tester.pumpAndSettle();
    expect(find.text('Discard this feedback?'), findsOneWidget);

    await tester.tap(find.text('Discard'));
    await tester.pumpAndSettle();
    expect(find.text('Send feedback'), findsNothing);
    expect(host.sent, isEmpty);
  });
}
