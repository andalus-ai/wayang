import 'package:material_ui/material_ui.dart';

import 'execution_status.dart';

/// Immutable display data for one item in an execution timeline.
@immutable
class WdsExecutionStep {
  const WdsExecutionStep({
    required this.id,
    required this.title,
    required this.status,
    this.description,
    this.duration,
    this.attempt,
    this.message,
    this.startedAt,
    this.completedAt,
  }) : assert(attempt == null || attempt > 0);

  final String id;
  final String title;
  final WdsExecutionStatus status;
  final String? description;
  final Duration? duration;
  final int? attempt;
  final String? message;
  final DateTime? startedAt;
  final DateTime? completedAt;
}
