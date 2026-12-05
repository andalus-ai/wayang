import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import '../../packages/wy_schema/lib/definitions/definitions_screen.dart';
import 'package:wayang_studio/models/wayang.dart';
import 'package:wayang_studio/providers/app_providers.dart';
import 'package:wayang_studio/design_system/wds.dart';

class _FakeRepo extends WayangRepository {
  _FakeRepo()
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));

  final loads = <String>[];
  final saves = <(String, int?)>[];

  @override
  Future<List<DefinitionSummary>> listDefinitions(DefinitionKind kind,
          {String? projectId}) async =>
      [
        for (final id in ['alpha', 'beta'])
          DefinitionSummary(
              kind: kind, id: id, name: id, hasDraft: true, latestVersion: 0),
      ];

  @override
  Future<StoredDefinition> loadForEditing(
      DefinitionKind kind, String id) async {
    loads.add(id);
    return StoredDefinition(
        kind: kind,
        id: id,
        version: 0,
        revision: 1,
        document: {'id': id, 'name': id});
  }

  @override
  Future<StoredDefinition> saveDraft(
      DefinitionKind kind, String id, Map<String, dynamic> doc,
      {int? revision}) async {
    saves.add((id, revision));
    return StoredDefinition(
        kind: kind,
        id: id,
        version: 0,
        revision: (revision ?? 0) + 1,
        document: doc);
  }
}

Finder get _editor =>
    find.byWidgetPredicate((w) => w is TextField && w.expands);

Future<_FakeRepo> _open(WidgetTester tester,
    {Size size = const Size(1600, 1200)}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  final repo = _FakeRepo();
  await tester.pumpWidget(ProviderScope(
    overrides: [repositoryProvider.overrideWithValue(repo)],
    child: const MaterialApp(
        home: Scaffold(body: DefinitionsScreen(kind: DefinitionKind.decision))),
  ));
  await tester.pumpAndSettle();
  expect(find.byType(WdsPageHeader), findsOneWidget);
  expect(find.byType(WdsSurface), findsOneWidget);
  expect(find.byType(WdsSearchField), findsOneWidget);
  if (size.width >= 900) {
    expect(find.byType(WdsEmptyState), findsOneWidget);
  } else {
    expect(find.byKey(const ValueKey('definition-back-to-list')), findsNothing);
  }
  return repo;
}

void main() {
  testWidgets(
      'unsaved edits stop you leaving, Save clears the marker, and the draft revision is sent back',
      (tester) async {
    final repo = await _open(tester);

    await tester.tap(find.text('alpha'));
    await tester.pumpAndSettle();
    expect(repo.loads, ['alpha']);
    expect(find.text('Save draft'), findsOneWidget);

    await tester.enterText(_editor, '{"id":"alpha","name":"edited"}');
    await tester.pumpAndSettle();
    expect(find.text('Save draft *'), findsOneWidget);

    // Opening another one asks first; Stay keeps the edit and loads nothing.
    await tester.tap(find.text('beta'));
    await tester.pumpAndSettle();
    expect(find.text('Unsaved changes'), findsOneWidget);
    await tester.tap(find.text('Stay'));
    await tester.pumpAndSettle();
    expect(repo.loads, ['alpha']);
    expect(find.text('Save draft *'), findsOneWidget);

    // Save and the marker goes; the revision that was loaded is what the save sends.
    await tester.tap(find.text('Save draft *'));
    await tester.pumpAndSettle();
    expect(repo.saves, [('alpha', 1)]);
    expect(find.text('Save draft'), findsOneWidget);

    // Ctrl+S saves too (the second save carries the revision the first returned).
    await tester.enterText(_editor, '{"id":"alpha","name":"again"}');
    await tester.pumpAndSettle();
    await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
    await tester.sendKeyEvent(LogicalKeyboardKey.keyS);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
    await tester.pumpAndSettle();
    expect(repo.saves, [('alpha', 1), ('alpha', 2)]);

    // Edit again, then Discard: the other definition opens with its own text.
    await tester.enterText(_editor, '{"id":"alpha","name":"third"}');
    await tester.pumpAndSettle();
    await tester.tap(find.text('beta'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Discard changes'));
    await tester.pumpAndSettle();
    expect(repo.loads, ['alpha', 'beta']);
    expect(find.text('Save draft'), findsOneWidget);
  });

  testWidgets('New refuses an id that is taken or malformed', (tester) async {
    await _open(tester);
    await tester.tap(find.text('New'));
    await tester.pumpAndSettle();

    ElevatedButton create() => tester
        .widget<ElevatedButton>(find.widgetWithText(ElevatedButton, 'Create'));
    expect(create().onPressed, isNull, reason: 'empty');

    await tester.enterText(find.byType(TextField).last, 'alpha');
    await tester.pumpAndSettle();
    expect(create().onPressed, isNull, reason: 'taken');

    await tester.enterText(find.byType(TextField).last, 'bad id');
    await tester.pumpAndSettle();
    expect(create().onPressed, isNull, reason: 'malformed');

    await tester.enterText(find.byType(TextField).last, 'gamma');
    await tester.pumpAndSettle();
    expect(create().onPressed, isNotNull);
    await tester.tap(find.widgetWithText(ElevatedButton, 'Create'));
    await tester.pumpAndSettle();
    expect(find.text('gamma'), findsOneWidget,
        reason: 'the new document is open');
  });

  testWidgets('narrow layouts switch between the definition library and editor',
      (tester) async {
    await _open(tester, size: const Size(390, 844));

    expect(find.byType(WdsSearchField), findsOneWidget);
    await tester.tap(find.text('alpha').first);
    await tester.pumpAndSettle();

    expect(
        find.byKey(const ValueKey('definition-back-to-list')), findsOneWidget);
    expect(_editor, findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('definition-back-to-list')));
    await tester.pumpAndSettle();

    expect(find.byType(WdsSearchField), findsOneWidget);
    expect(find.text('beta'), findsOneWidget);
  });

  test(
      'a new skill starts with an empty instructions field; other kinds do not',
      () {
    expect(newDefinitionTemplate(DefinitionKind.skill, 's1'),
        {'id': 's1', 'name': 's1', 'instructions': ''});
    expect(newDefinitionTemplate(DefinitionKind.agent, 'a1'),
        {'id': 'a1', 'name': 'a1'});
    expect(DefinitionKind.skill.path, 'skill');
  });
}
