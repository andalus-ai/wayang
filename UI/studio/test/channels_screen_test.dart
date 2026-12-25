import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_internal_plugin/channels/channels_host.dart';
import 'package:wy_internal_plugin/channels/channels_screen.dart';
import 'package:wds/wds.dart';

class _FakeChannelsHost implements ChannelsHost {
  _FakeChannelsHost();

  final triggers = <ChannelTrigger>[
    const ChannelTrigger(
        id: 't1',
        kind: 'telegram',
        processId: 'orders',
        enabled: true,
        config: {}),
  ];
  final createdTriggers = <String>[];
  final createdConnections = <String>[];

  @override
  Future<List<ChannelProcessOption>> listPublishedProcesses() async =>
      const [ChannelProcessOption(id: 'orders', name: 'Orders')];

  @override
  Future<List<ChannelTrigger>> listTriggers() async => List.of(triggers);

  @override
  Future<ChannelTriggerCreated> createTrigger({
    required String id,
    required String kind,
    required String processId,
    required Map<String, dynamic> config,
  }) async {
    createdTriggers.add(id);
    final t = ChannelTrigger(
        id: id,
        kind: kind,
        processId: processId,
        enabled: false,
        config: config);
    triggers.add(t);
    return ChannelTriggerCreated(trigger: t);
  }

  @override
  Future<List<ChannelOAuthConnection>> listOAuthConnections() async => const [
        ChannelOAuthConnection(
            id: 'old',
            provider: 'google',
            clientId: 'c',
            scopes: [],
            status: 'CONNECTED',
            secretRef: r'${secret:oauth.old}'),
      ];

  @override
  Future<ChannelOAuthConnection> createOAuthConnection({
    required String id,
    required String clientId,
    required String clientSecretName,
    required List<String> scopes,
    String provider = 'google',
  }) async {
    createdConnections.add(id);
    return ChannelOAuthConnection(
        id: id,
        provider: provider,
        clientId: clientId,
        scopes: scopes,
        status: 'PENDING',
        secretRef: '');
  }

  @override
  Future<void> setTriggerEnabled(String id, bool enabled) async {}

  @override
  Future<void> deleteTrigger(String id) async {}

  @override
  Future<String> authorizeOAuthConnection(String id) async => '';

  @override
  Future<void> deleteOAuthConnection(String id) async {}
}

Finder _field(String label) => find.byWidgetPredicate(
    (w) => w is TextField && (w.decoration?.labelText ?? '').startsWith(label));

Future<_FakeChannelsHost> _open(WidgetTester tester) async {
  tester.view.physicalSize = const Size(1600, 1400);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  final host = _FakeChannelsHost();
  await tester.pumpWidget(ProviderScope(
    overrides: [channelsHostProvider.overrideWithValue(host)],
    child: const MaterialApp(home: Scaffold(body: ChannelsScreen())),
  ));
  await tester.pumpAndSettle();
  expect(find.byType(WdsPageHeader), findsOneWidget);
  expect(find.byType(WdsBadge), findsWidgets);
  expect(find.byType(WdsSurface), findsOneWidget);
  return host;
}

void main() {
  testWidgets('the trigger dialog refuses a bad or taken id, then creates one',
      (tester) async {
    final host = await _open(tester);

    await tester.tap(find.text('New trigger'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(find.text('Give the trigger an id.'), findsOneWidget);

    await tester.enterText(_field('Trigger id'), 'my trigger');
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(find.textContaining("letters, digits, '_' and '-'"), findsOneWidget);

    await tester.enterText(_field('Trigger id'), 't1');
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(find.text('A trigger with this id already exists.'), findsOneWidget);
    expect(host.createdTriggers, isEmpty);

    await tester.enterText(_field('Trigger id'), 'telegram-me');
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(host.createdTriggers, ['telegram-me']);
    expect(find.text('New trigger'), findsOneWidget,
        reason: 'only the header button is left: the dialog closed');
  });

  testWidgets('the Gmail connection dialog checks every field before sending',
      (tester) async {
    final host = await _open(tester);

    await tester.tap(find.text('Connected accounts'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Connect Gmail'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(find.text('Enter the Google OAuth client id.'), findsOneWidget);

    await tester.enterText(_field('Google OAuth client id'), 'client-123');
    await tester.enterText(_field('Name of the secret'), 'bad name');
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(find.textContaining('Secret name:'), findsOneWidget);

    await tester.enterText(
        _field('Name of the secret'), 'GOOGLE_CLIENT_SECRET');
    await tester
        .tap(find.byType(CheckboxListTile).first); // the one preselected scope
    await tester.pumpAndSettle();
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(find.text('Pick at least one scope.'), findsOneWidget);

    await tester.tap(find.byType(CheckboxListTile).first);
    await tester.enterText(_field('Connection id'), 'old');
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(
        find.text('A connection with this id already exists.'), findsOneWidget);
    expect(host.createdConnections, isEmpty);

    await tester.enterText(_field('Connection id'), 'work');
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(host.createdConnections, ['work']);
  });
}
