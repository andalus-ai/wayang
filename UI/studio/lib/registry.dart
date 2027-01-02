import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_agent_plugin/agent/agents_plugins.dart';
import 'package:wy_agent_plugin/skills/skills_plugin.dart';
import 'package:wy_bpmn_plugin/bpmn_plugin.dart';
import 'package:wy_dmn_plugin/dmn_plugin.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';
import 'package:wy_schema/wy_schema.dart' show DefinitionKind;

import 'features/definition/definitions_screen.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';

Widget _agentsScreen(BuildContext _) =>
    const DefinitionsScreen(kind: DefinitionKind.agent);
Widget _skillsScreen(BuildContext _) =>
    const DefinitionsScreen(kind: DefinitionKind.skill);
Widget _pipelinesScreen(BuildContext _) =>
    const DefinitionsScreen(kind: DefinitionKind.pipeline);

final pluginRegistryProvider = Provider<List<StudioPlugin>>(
  (ref) => const [
    BpmnPlugin(),
    DmnPlugin(),
    AgentsPlugin(screenBuilder: _agentsScreen),
    SkillsPlugin(screenBuilder: _skillsScreen),
    PipelinesPlugin(screenBuilder: _pipelinesScreen),
  ],
);

/// The single validated inventory used by shell navigation, dock composition
/// and capability/mode projection.
final studioPluginCatalogProvider = Provider<StudioPluginCatalog>(
  (ref) => StudioPluginCatalog.fromPlugins(ref.watch(pluginRegistryProvider)),
);

List<StudioDockTab> allDockTabs(List<StudioPlugin> plugins) =>
    StudioPluginCatalog.fromPlugins(plugins).dockTabs;

List<MapEntry<String, PluginNavEntry>> allNavEntries(
  List<StudioPlugin> plugins, {
  String? modeId,
}) {
  final catalog = StudioPluginCatalog.fromPlugins(plugins);
  if (modeId == null) {
    return [
      for (final plugin in catalog.plugins)
        if (plugin.navEntry != null) MapEntry(plugin.id, plugin.navEntry!),
    ];
  }
  return catalog.navigationEntriesForMode(modeId);
}

List<StudioCapabilityManifest> allCapabilityManifests(
  List<StudioPlugin> plugins,
) =>
    StudioPluginCatalog.fromPlugins(plugins).capabilityManifests;

List<String> validateStudioPlugins(List<StudioPlugin> plugins) {
  try {
    StudioPluginCatalog.fromPlugins(plugins);
    return const [];
  } on ArgumentError catch (error) {
    return [error.message.toString()];
  }
}

/// Mode-to-capability projection built from the same validated plugin inventory.
final studioModeRegistryProvider = Provider<StudioModeRegistry>(
  (ref) => StudioModeRegistry.fromPlugins(
    ref.watch(studioPluginCatalogProvider).plugins,
    modes: [
      for (final mode in StudioMode.values)
        StudioModeDefinition(
          id: mode.name,
          label: mode.label,
          tagline: mode.tagline,
          description: mode.description,
        ),
    ],
  ),
);
