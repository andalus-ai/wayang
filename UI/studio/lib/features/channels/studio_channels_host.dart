import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_internal_plugin/channels/channels_host.dart';
import 'package:wy_schema/wy_schema.dart';

import 'package:wy_secret/secrets/models/oauth_connection.dart';
import 'package:wy_studio_runs/runs/core/trigger.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';

/// Studio adapter. All transport, tenant and authorization concerns remain
/// behind [WayangRepository].
class StudioChannelsHost implements ChannelsHost {
  StudioChannelsHost(this._ref);
  final Ref _ref;

  WayangRepository get _repository => _ref.read(repositoryProvider);

  @override
  Future<List<ChannelTrigger>> listTriggers() async =>
      (await _repository.listTriggers()).map(_trigger).toList(growable: false);

  @override
  Future<List<ChannelOAuthConnection>> listOAuthConnections() async =>
      (await _repository.listOAuthConnections())
          .map(_connection)
          .toList(growable: false);

  @override
  Future<List<ChannelProcessOption>> listPublishedProcesses() async =>
      (await _repository.listDefinitions(DefinitionKind.process))
          .where((item) => item.isPublished)
          .map((item) => ChannelProcessOption(id: item.id, name: item.name))
          .toList(growable: false);

  @override
  Future<ChannelTriggerCreated> createTrigger({
    required String id,
    required String kind,
    required String processId,
    required Map<String, dynamic> config,
  }) async {
    final result = await _repository.createTrigger(
      id: id,
      kind: kind,
      processId: processId,
      config: config,
    );
    return ChannelTriggerCreated(
      trigger: _trigger(result.trigger),
      webhookSecret: result.webhookSecret,
      webhookPath: result.webhookPath,
    );
  }

  @override
  Future<void> setTriggerEnabled(String id, bool enabled) =>
      _repository.setTriggerEnabled(id, enabled);

  @override
  Future<void> deleteTrigger(String id) => _repository.deleteTrigger(id);

  @override
  Future<ChannelOAuthConnection> createOAuthConnection({
    required String id,
    required String clientId,
    required String clientSecretName,
    required List<String> scopes,
  }) async =>
      _connection(await _repository.createOAuthConnection(
        id: id,
        clientId: clientId,
        clientSecretName: clientSecretName,
        scopes: scopes,
      ));

  @override
  Future<String> authorizeOAuthConnection(String id) =>
      _repository.authorizeOAuthConnection(id);

  @override
  Future<void> deleteOAuthConnection(String id) =>
      _repository.deleteOAuthConnection(id);

  ChannelTrigger _trigger(TriggerInfo value) => ChannelTrigger(
        id: value.id,
        kind: value.kind,
        processId: value.processId,
        enabled: value.enabled,
        config: value.config,
        lastPolledAt: value.lastPolledAt,
        lastError: value.lastError,
        consecutiveFailures: value.consecutiveFailures,
      );

  ChannelOAuthConnection _connection(OAuthConnectionInfo value) =>
      ChannelOAuthConnection(
        id: value.id,
        provider: value.provider,
        clientId: value.clientId,
        scopes: value.scopes,
        status: value.status,
        secretRef: value.secretRef,
        connectedAt: value.connectedAt,
      );
}
