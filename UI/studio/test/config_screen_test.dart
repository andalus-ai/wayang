import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/features/release/models/config_item.dart';
import 'package:wayang_studio/features/release/provider/config_provider.dart';
import 'package:wayang_studio/features/release/screens/config_screen.dart';
import 'package:wayang_studio/providers/repository_provider.dart';
import 'package:wy_schema/wy_schema.dart' show Project;

class _FakeRepo extends WayangRepository {
  _FakeRepo()
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));

  final puts = <(String, String)>[];
  Completer<ConfigItem>? pending;

  @override
  Future<List<Project>> listProjects() async => const [];

  @override
  Future<List<ConfigItem>> listConfig({String? project}) async => const [
        ConfigItem(key: 'BASE_URL', value: 'https://api.example', version: 2),
        ConfigItem(key: 'RETRIES', value: '3', version: 1),
      ];

  @override
  Future<ConfigItem> putConfig(String key, String value, {String? project}) {
    puts.add((key, value));
    return (pending = Completer<ConfigItem>()).future;
  }
}

Finder _field(String label) => find.byWidgetPredicate(
    (w) => w is TextField && (w.decoration?.labelText ?? '').startsWith(label));

Future<_FakeRepo> _open(WidgetTester tester) async {
  tester.view.physicalSize = const Size(1600, 1200);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  final repo = _FakeRepo();
  await tester.pumpWidget(ProviderScope(
    overrides: [repositoryProvider.overrideWithValue(repo)],
    child: const MaterialApp(home: Scaffold(body: ConfigScreen())),
  ));
  await tester.pumpAndSettle();
  return repo;
}

void main() {
  test('filterConfig matches words in the name or the value', () {
    const all = [
      ConfigItem(key: 'BASE_URL', value: 'https://api.example', version: 1),
      ConfigItem(key: 'RETRIES', value: '3', version: 1),
    ];
    expect(filterConfig(all, '').length, 2);
    expect(filterConfig(all, 'base').map((c) => c.key), ['BASE_URL']);
    expect(filterConfig(all, 'example url').map((c) => c.key), ['BASE_URL']);
    expect(filterConfig(all, 'zzz'), isEmpty);
  });

  testWidgets('search narrows the list', (tester) async {
    await _open(tester);
    expect(find.text('RETRIES'), findsOneWidget);
    await tester.enterText(find.byType(TextField).first, 'base');
    await tester.pumpAndSettle();
    expect(find.text('RETRIES'), findsNothing);
    expect(find.text('BASE_URL'), findsOneWidget);
    await tester.enterText(find.byType(TextField).first, 'zzz');
    await tester.pumpAndSettle();
    expect(find.text('No setting matches'), findsOneWidget);
  });

  testWidgets(
      'the dialog puts name errors on the name, sends once, and skips an unchanged edit',
      (tester) async {
    final repo = await _open(tester);

    await tester.tap(find.text('Add setting'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(tester.widget<TextField>(_field('Name')).decoration?.errorText,
        isNotNull);

    await tester.enterText(_field('Name'), 'API_TOKEN');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.textContaining('looks like a credential'), findsOneWidget);
    expect(repo.puts, isEmpty);

    await tester.enterText(_field('Name'), 'TIMEOUT_MS');
    await tester.enterText(_field('Value'), '5000');
    await tester.tap(find.text('Save'));
    await tester.pump();
    await tester.pump();
    expect(find.byType(CircularProgressIndicator), findsOneWidget,
        reason: 'saving: Save shows a spinner and is disabled');
    await tester.tap(find.byType(CircularProgressIndicator),
        warnIfMissed: false);
    await tester.pump();
    expect(repo.puts, [('TIMEOUT_MS', '5000')]);
    repo.pending!.complete(
        const ConfigItem(key: 'TIMEOUT_MS', value: '5000', version: 1));
    await tester.pumpAndSettle();
    expect(_field('Value'), findsNothing, reason: 'the dialog closed');

    // Editing an existing setting without changing the value sends nothing.
    await tester.tap(find.text('RETRIES'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(repo.puts, hasLength(1));
    expect(_field('Value'), findsNothing);
  });
}
