import 'package:material_ui/material_ui.dart';

enum WdsNodePortDirection { input, output }

enum WdsNodePortKind { data, control, event }

/// Metadata for a node's visual connection point.
@immutable
class WdsNodePortData {
  const WdsNodePortData({
    required this.id,
    required this.label,
    this.kind = WdsNodePortKind.data,
    this.description,
    this.isConnected = false,
    this.isRequired = false,
    this.enabled = true,
  });

  final String id;
  final String label;
  final WdsNodePortKind kind;
  final String? description;
  final bool isConnected;
  final bool isRequired;
  final bool enabled;
}
