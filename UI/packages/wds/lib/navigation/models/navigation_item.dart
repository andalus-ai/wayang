import 'package:material_ui/material_ui.dart';

/// A presentation-only destination used by WDS navigation components.
///
/// The application owns destination identity and navigation behavior; WDS
/// only renders the supplied items and reports the selected key.
@immutable
class WdsNavigationItem {
  const WdsNavigationItem({
    required this.key,
    required this.label,
    required this.icon,
    this.group,
  });

  final String key;
  final String label;
  final IconData icon;
  final String? group;
}
