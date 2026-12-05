import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_agent_plugin/agents_plugins.dart';
import 'package:wy_bpmn_plugin/bpmn_plugin.dart';
import 'package:wy_dmn_plugin/dmn_plugin.dart';
import 'package:wy_plugin_core/plugins/capability_manifest.dart';
import 'package:wy_plugin_core/plugins/mode_registry.dart';
import 'package:wy_plugin_core/plugins/plugin.dart';

final pluginRegistryProvider = Provider<List<StudioPlugin>>(
  (ref) => const [
    BpmnPlugin(),
    DmnPlugin(),
    AgentsPlugin(),
    SkillsPlugin(),
    PipelinesPlugin(),
  ],
);
List<StudioDockTab> allDockTabs(List<StudioPlugin> plugins) => [
      for (final p in plugins) ...p.dockTabs,
    ];
List<MapEntry<String, PluginNavEntry>> allNavEntries(
  List<StudioPlugin> plugins,
) =>
    [
      for (final p in plugins)
        if (p.navEntry != null) MapEntry(p.id, p.navEntry!),
    ];
List<StudioCapabilityManifest> allCapabilityManifests(
  List<StudioPlugin> plugins,
) =>
    [for (final plugin in plugins) plugin.capabilityManifest];

List<String> validateStudioPlugins(List<StudioPlugin> plugins) {
  final errors = <String>[];
  final manifests = allCapabilityManifests(plugins);
  for (var i = 0; i < plugins.length; i++) {
    if (plugins[i].id != manifests[i].id) {
      errors.add(
        'Plugin "${plugins[i].id}" declares capability "${manifests[i].id}".',
      );
    }
  }
  errors.addAll(validateStudioCapabilityManifests(manifests));
  return List.unmodifiable(errors);
}

/// Mode-to-capability projection built from the same validated plugin inventory.
final studioModeRegistryProvider = Provider<StudioModeRegistry>(
  (ref) => StudioModeRegistry.fromPlugins(ref.watch(pluginRegistryProvider)),
);
