import 'package:material_ui/material_ui.dart';

/// Immutable event row data. Formatting and event acquisition stay with host.
@immutable
class WdsExecutionEvent {
  const WdsExecutionEvent({
    required this.id,
    required this.timestamp,
    required this.title,
    required this.message,
    this.level = WdsExecutionEventLevel.info,
    this.source,
    this.details,
  });

  final String id;
  final DateTime timestamp;
  final String title;
  final String message;
  final WdsExecutionEventLevel level;
  final String? source;
  final String? details;
}

enum WdsExecutionEventLevel { debug, info, warning, error }
