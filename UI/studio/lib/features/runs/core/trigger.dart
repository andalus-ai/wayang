import 'package:wy_core/utils/utils.dart';

/// A trigger as listed by the API. The webhook secret is only ever returned by the create call.
class TriggerInfo {
  const TriggerInfo({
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

  bool get isPoll => kind == 'POLL';

  /// `telegram`, `gmail`, `slack`, `whatsapp`, or `webhook`.
  String get channel => kind == 'SCHEDULE'
      ? 'schedule'
      : (config['source'] ?? config['auth'] ?? 'webhook').toString();

  bool get isSchedule => kind == 'SCHEDULE';

  factory TriggerInfo.fromJson(Map<String, dynamic> j) => TriggerInfo(
        id: j['id'] as String,
        kind: (j['kind'] as String?) ?? 'WEBHOOK',
        processId: (j['processId'] as String?) ?? '',
        enabled: j['enabled'] == true,
        config: j['config'] is Map
            ? Map<String, dynamic>.from(j['config'] as Map)
            : <String, dynamic>{},
        lastPolledAt: parseTime(j['lastPolledAt']),
        lastError: j['lastError'] as String?,
        consecutiveFailures: (j['consecutiveFailures'] as num?)?.toInt() ?? 0,
      );
}

/// Result of creating a trigger; [webhookSecret] is shown once.
class CreatedTrigger {
  const CreatedTrigger(
      {required this.trigger, this.webhookSecret, this.webhookPath});
  final TriggerInfo trigger;
  final String? webhookSecret;
  final String? webhookPath;
}
