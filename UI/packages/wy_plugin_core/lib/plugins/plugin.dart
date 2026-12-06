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
    this.group,
    this.order = 0,
  });

  final String label;
  final IconData icon;
  final WidgetBuilder builder;

  /// Optional host navigation group. Null lets the host choose a default.
  final String? group;

  /// Stable ordering hint within the navigation group.
  final int order;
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

/// Validated, immutable snapshot of the plugins installed in this Studio host.
///
/// The catalog is a composition contract, not a dynamic loader or security
/// boundary. The host still owns activation, routing and authorization.
class StudioPluginCatalog {
  StudioPluginCatalog._(this.plugins);

  factory StudioPluginCatalog.fromPlugins(List<StudioPlugin> plugins) {
    final errors = <String>[];
    final pluginIds = <String>{};
    final navIds = <String>{};
    final dockIds = <String>{};
    final manifests = <StudioCapabilityManifest>[];

    for (final plugin in plugins) {
      if (plugin.id.trim().isEmpty || !pluginIds.add(plugin.id)) {
        errors.add('Duplicate or empty Studio plugin ID "${plugin.id}".');
      }
      final manifest = plugin.capabilityManifest;
      manifests.add(manifest);
      if (plugin.id != manifest.id) {
        errors.add(
          'Plugin "${plugin.id}" declares capability "${manifest.id}".',
        );
      }
      final navEntry = plugin.navEntry;
      if (navEntry != null && !navIds.add(plugin.id)) {
        errors.add('Duplicate Studio navigation key "${plugin.id}".');
      }
      for (final tab in plugin.dockTabs) {
        if (tab.id.trim().isEmpty || !dockIds.add(tab.id)) {
          errors.add('Duplicate or empty Studio dock tab ID "${tab.id}".');
        }
      }
    }

    errors.addAll(validateStudioCapabilityManifests(manifests));
    if (errors.isNotEmpty) {
      throw ArgumentError(
        'Invalid Studio plugin catalog: ${errors.join(' ')}',
      );
    }
    return StudioPluginCatalog._(List.unmodifiable(plugins));
  }

  final List<StudioPlugin> plugins;

  List<StudioDockTab> get dockTabs => List.unmodifiable([
        for (final plugin in plugins) ...plugin.dockTabs,
      ]);

  /// Navigation entries are filtered by the plugin manifest's mode metadata.
  /// Empty mode declarations mean the plugin is available in every mode.
  List<MapEntry<String, PluginNavEntry>> navigationEntriesForMode(
    String modeId,
  ) =>
      List.unmodifiable([
        for (final plugin in plugins)
          if (plugin.navEntry != null)
            if (modeId == 'all' ||
                plugin.capabilityManifest.studioModes.isEmpty ||
                plugin.capabilityManifest.studioModes.contains(modeId))
              MapEntry(plugin.id, plugin.navEntry!),
      ]);

  List<StudioCapabilityManifest> get capabilityManifests =>
      List.unmodifiable([
        for (final plugin in plugins) plugin.capabilityManifest,
      ]);
}
