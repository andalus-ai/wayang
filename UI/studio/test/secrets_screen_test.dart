import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/features/secrets/models/secret_meta.dart';
import 'package:wayang_studio/features/secrets/provider/secret_provider.dart';
import 'package:wayang_studio/features/secrets/secrets_screen.dart';
import 'package:wayang_studio/providers/repository_provider.dart';

class _FakeRepo extends WayangRepository {
  _FakeRepo()
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));

  final puts = <(String, String)>[];
  Completer<SecretMeta>? pending;

  @override
  Future<List<SecretMeta>> listSecrets() async =>
      [const SecretMeta(name: 'CRM_TOKEN', version: 3, keyId: 'k1')];

  @override
  Future<SecretMeta> putSecret(String name, String value) {
    puts.add((name, value));
    return (pending = Completer<SecretMeta>()).future;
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
    child: const MaterialApp(home: Scaffold(body: SecretsScreen())),
  ));
  await tester.pumpAndSettle();
  return repo;
}

void main() {
  testWidgets('the list shows names and metadata, never a value',
      (tester) async {
    await _open(tester);
    expect(find.text('CRM_TOKEN'), findsOneWidget);
    expect(find.textContaining('v3'), findsOneWidget);
    expect(find.byTooltip('Delete secret'), findsOneWidget);
  });

  testWidgets(
      'the dialog masks the value, checks both fields, and saves once however often Save is pressed',
      (tester) async {
    final repo = await _open(tester);
    await tester.tap(find.text('Set secret'));
    await tester.pumpAndSettle();

    expect(tester.widget<TextField>(_field('Value')).obscureText, isTrue);

    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(tester.widget<TextField>(_field('Name')).decoration?.errorText,
        isNotNull,
        reason: 'an empty name is refused');

    await tester.enterText(_field('Name'), 'bad name');
    await tester.enterText(_field('Value'), 'hunter2');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(tester.widget<TextField>(_field('Name')).decoration?.errorText,
        isNotNull);
    expect(repo.puts, isEmpty);

    await tester.enterText(_field('Name'), 'NEW_KEY');
    await tester.enterText(_field('Value'), '');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.text('Enter a value.'), findsOneWidget);
    expect(repo.puts, isEmpty);

    await tester.enterText(_field('Value'), 'hunter2');
    await tester.tap(find.text('Save'));
    await tester.pump();
    await tester.pump();
    expect(find.byType(CircularProgressIndicator), findsOneWidget);
    await tester.tap(find.byType(ElevatedButton), warnIfMissed: false);
    await tester.pump();
    expect(repo.puts, [('NEW_KEY', 'hunter2')]);

    repo.pending!
        .complete(const SecretMeta(name: 'NEW_KEY', version: 1, keyId: 'k1'));
    await tester.pumpAndSettle();
    expect(find.text('Value'), findsNothing, reason: 'the dialog closed');
  });
}
