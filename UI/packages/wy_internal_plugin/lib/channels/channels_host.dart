import 'package:flutter_riverpod/flutter_riverpod.dart';

/// Process choices exposed to the Channels editor without leaking Studio models.
class ChannelProcessOption {
  const ChannelProcessOption({required this.id, required this.name});
  final String id;
  final String name;
}

/// Trigger metadata. Webhook secrets are present only on the one-time create result.
class ChannelTrigger {
  const ChannelTrigger({
    required this.id,
    required this.kind,
    required this.processId,
    required this.enabled,
    required this.config,
    this.lastPolledAt,
    this.lastError,
    this.consecutiveFailures = 0,
  });
  final String id;
  final String kind;
  final String processId;
  final bool enabled;
  final Map<String, dynamic> config;
  final DateTime? lastPolledAt;
  final String? lastError;
  final int consecutiveFailures;

  bool get isSchedule => kind == 'SCHEDULE';
  String get channel => isSchedule
      ? 'schedule'
      : (config['source'] ?? config['auth'] ?? 'webhook').toString();
}

class ChannelTriggerCreated {
  const ChannelTriggerCreated({
    required this.trigger,
    this.webhookSecret,
    this.webhookPath,
  });
  final ChannelTrigger trigger;
  final String? webhookSecret;
  final String? webhookPath;
}

/// OAuth connection metadata. This DTO intentionally contains no token material.
class ChannelOAuthConnection {
  const ChannelOAuthConnection({
    required this.id,
    required this.provider,
    required this.clientId,
    required this.scopes,
    required this.status,
    required this.secretRef,
    this.connectedAt,
  });
  final String id;
  final String provider;
  final String clientId;
  final List<String> scopes;
  final String status;
  final String secretRef;
  final DateTime? connectedAt;
}

/// Feature-owned operations required by the Channels UI.
///
/// Implementations retain API clients, authentication, tenant context and
/// authorization inside the host. The plugin receives only typed data and
/// narrow operations; it never receives a repository or transport object.
abstract interface class ChannelsHost {
  Future<List<ChannelTrigger>> listTriggers();
  Future<List<ChannelOAuthConnection>> listOAuthConnections();
  Future<List<ChannelProcessOption>> listPublishedProcesses();

  Future<ChannelTriggerCreated> createTrigger({
    required String id,
    required String kind,
    required String processId,
    required Map<String, dynamic> config,
  });
  Future<void> setTriggerEnabled(String id, bool enabled);
  Future<void> deleteTrigger(String id);

  Future<ChannelOAuthConnection> createOAuthConnection({
    required String id,
    required String clientId,
    required String clientSecretName,
    required List<String> scopes,
  });
  Future<String> authorizeOAuthConnection(String id);
  Future<void> deleteOAuthConnection(String id);
}

final channelsHostProvider = Provider<ChannelsHost>((ref) {
  throw StateError(
    'ChannelsHost was not supplied by the containing application.',
  );
});
