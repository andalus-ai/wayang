import 'package:wy_core/utils/utils.dart';

/// A pending wait: a human task, a timer or a message correlation.
class TaskView {
  const TaskView({
    required this.token,
    required this.runId,
    required this.nodeId,
    required this.kind,
    this.title,
    this.assignee,
    this.info = const {},
    this.dueAt,
    this.messageName,
    this.correlationKey,
  });

  final String token;
  final String runId;
  final String nodeId;

  /// `human`, `timer` or `message`.
  final String kind;
  final String? title;
  final String? assignee;
  final Map<String, dynamic> info;
  final DateTime? dueAt;
  final String? messageName;
  final String? correlationKey;

  factory TaskView.fromJson(Map<String, dynamic> j) => TaskView(
        token: j['token'] as String,
        runId: j['runId'] as String,
        nodeId: j['nodeId'] as String,
        kind: (j['kind'] as String?) ?? 'human',
        title: j['title'] as String?,
        assignee: j['assignee'] as String?,
        info: asMap(j['info']),
        dueAt: parseTime(j['dueAt']),
        messageName: j['messageName'] as String?,
        correlationKey: j['correlationKey'] as String?,
      );
}
