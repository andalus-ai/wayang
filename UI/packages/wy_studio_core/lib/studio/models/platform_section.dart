import 'package:material_ui/material_ui.dart';

/// A fixed, platform-level navigation section. Plugin-owned sections (Process Designer, Decision Tables, Agents)
/// come from `plugins/registry.dart` and are merged in by the shell.
class PlatformSection {
  const PlatformSection({
    required this.key,
    required this.label,
    required this.icon,
  });
  final String key;
  final String label;
  final IconData icon;
}
