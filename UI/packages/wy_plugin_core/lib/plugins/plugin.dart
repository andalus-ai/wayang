import 'package:material_ui/material_ui.dart';

import 'capability_manifest.dart';

/// A self-contained feature module. The shell and Studio dock are assembled
/// from registered plugins. Capability metadata is separate from executable
/// runtime components and does not imply dynamic loading.
abstract class StudioPlugin {
  const StudioPlugin();

  String get id;
  String get name;
  String get description;
  IconData get icon;

  /// Versioned authoring/runtime contribution inventory for this realm.
  StudioCapabilityManifest get capabilityManifest;

  PluginNavEntry? get navEntry => null;
  List<StudioDockTab> get dockTabs => const [];
}

class PluginNavEntry {
  const PluginNavEntry({
    required this.label,
    required this.icon,
    required this.builder,
  });
  final String label;
  final IconData icon;
  final WidgetBuilder builder;
}

class StudioDockTab {
  const StudioDockTab({
    required this.id,
    required this.label,
    required this.icon,
    required this.builder,
  });
  final String id;
  final String label;
  final IconData icon;
  final WidgetBuilder builder;
}
