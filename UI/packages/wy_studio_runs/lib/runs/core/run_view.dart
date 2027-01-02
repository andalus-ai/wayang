import 'package:wy_core/utils/utils.dart';

import 'task_view.dart';

enum RunStatus {
  running,
  waiting,
  completed,
  failed,
  cancelled;

  bool get isTerminal =>
      this == completed || this == failed || this == cancelled;

  static RunStatus parse(Object? v) => RunStatus.values.firstWhere(
        (s) => s.name == '$v'.toLowerCase(),
        orElse: () => RunStatus.running,
      );
}

class RunView {
  const RunView({
    required this.id,
    required this.processId,
    required this.version,
    required this.status,
    this.variables = const {},
    this.executedNodes = const [],
    this.waiting = const [],
    this.error,
    this.startedBy,
    this.startedAt,
    this.finishedAt,
  });

  final String id;
  final String processId;
  final int version;
  final RunStatus status;
  final Map<String, dynamic> variables;

  /// Nodes that did real work, in order: lets the canvas highlight the path taken.
  final List<String> executedNodes;
  final List<TaskView> waiting;
  final String? error;
  final String? startedBy;
  final DateTime? startedAt;
  final DateTime? finishedAt;

  factory RunView.fromJson(Map<String, dynamic> j) => RunView(
        id: j['id'] as String,
        processId: (j['processId'] as String?) ?? '',
        version: (j['version'] as num?)?.toInt() ?? 0,
        status: RunStatus.parse(j['status']),
        variables: asMap(j['variables']),
        executedNodes: [for (final n in asList(j['executedNodes'])) '$n'],
        waiting: [
          for (final t in asList(j['waiting'])) TaskView.fromJson(asMap(t))
        ],
        error: j['error'] as String?,
        startedBy: j['startedBy'] as String?,
        startedAt: parseTime(j['startedAt']),
        finishedAt: parseTime(j['finishedAt']),
      );
}
