import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_internal_plugin/channels/channels_host.dart';

class _FakeChannelsHost implements ChannelsHost {
  @override
  Future<List<ChannelTrigger>> listTriggers() async => const [
        ChannelTrigger(
          id: 'telegram-main',
          kind: 'POLL',
          processId: 'assistant',
          enabled: true,
          config: {'source': 'telegram'},
        ),
      ];
  @override
  Future<List<ChannelOAuthConnection>> listOAuthConnections() async => const [];
  @override
  Future<List<ChannelProcessOption>> listPublishedProcesses() async =>
      const [ChannelProcessOption(id: 'assistant', name: 'Assistant')];
  @override
  Future<ChannelTriggerCreated> createTrigger({
    required String id,
    required String kind,
    required String processId,
    required Map<String, dynamic> config,
  }) async => ChannelTriggerCreated(
        trigger: ChannelTrigger(
          id: id,
          kind: kind,
          processId: processId,
          enabled: false,
          config: config,
        ),
        webhookSecret: 'one-time-secret',
      );
  @override
  Future<void> setTriggerEnabled(String id, bool enabled) async {}
  @override
  Future<void> deleteTrigger(String id) async {}
  @override
  Future<ChannelOAuthConnection> createOAuthConnection({
    required String id,
    required String clientId,
    required String clientSecretName,
    required List<String> scopes,
  }) async => ChannelOAuthConnection(
        id: id,
        provider: 'google',
        clientId: clientId,
        scopes: scopes,
        status: 'PENDING',
        secretRef: r'${secret:oauth.$id}',
      );
  @override
  Future<String> authorizeOAuthConnection(String id) async =>
      'https://example.test/authorize';
  @override
  Future<void> deleteOAuthConnection(String id) async {}
}

void main() {
  test('provider requires the containing host to supply an adapter', () {
    expect(
      () => ProviderContainer().read(channelsHostProvider),
      throwsStateError,
    );
  });

  test('host contract exposes typed channel metadata and operations', () async {
    final container = ProviderContainer(
      overrides: [
        channelsHostProvider.overrideWith((ref) => _FakeChannelsHost()),
      ],
    );
    addTearDown(container.dispose);

    final host = container.read(channelsHostProvider);
    expect((await host.listTriggers()).single.channel, 'telegram');
    expect((await host.listPublishedProcesses()).single.name, 'Assistant');
    expect(
      (await host.createTrigger(
        id: 'hook',
        kind: 'WEBHOOK',
        processId: 'assistant',
        config: const {},
      )).webhookSecret,
      'one-time-secret',
    );
  });
}
