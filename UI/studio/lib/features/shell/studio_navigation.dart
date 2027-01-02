import 'package:material_ui/material_ui.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';
import 'package:wy_studio_core/studio/platform.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';
import 'package:wy_dashboard/dashboard/dashboard_screen.dart';
import 'package:wy_studio_runs/runs/runs_screen.dart';
import 'package:wy_internal_plugin/channels/channels_screen.dart';
import 'package:wy_mapper/mapper/mapper_screen.dart';
import 'package:wy_agent_plugin/mcp/mcp_screen.dart';
import 'package:wy_release/release/screens/config_screen.dart';
import 'package:wy_release/release/screens/release_screen.dart';
import 'package:wy_secret/secrets/secrets_screen.dart';
import 'package:wy_feedback_plugin/feedback/feedback_screen.dart';

import '../components/component_catalog_screen.dart';
import '../projects/projects_screen.dart';
import '../workspace/workspace_screen.dart';
import '../settings/settings_screen.dart';
import '../surfaces/surfaces_screen.dart';
import '../tasks/tasks_screen.dart';

/// One entry in the assembled navigation — either a fixed platform section
/// or a plugin's [PluginNavEntry], unified so the rail/compact-nav/top-bar
/// don't need to know which.
class StudioNavigationItem {
  const StudioNavigationItem(
      {required this.key,
      required this.label,
      required this.icon,
      required this.builder,
      required this.group,
      this.order = 0});
  final String key;
  final String label;
  final IconData icon;
  final WidgetBuilder builder;
  final String group;
  final int order;
}

const _platformScreenBuilders = <String, WidgetBuilder>{
  'components': _componentsBuilder,
  'runs': _runsBuilder,
  'tasks': _tasksBuilder,
  'projects': _projectsBuilder,
  'channels': _channelsBuilder,
  'mapper': _mapperBuilder,
  'mcp': _mcpBuilder,
  'secrets': _secretsBuilder,
  'config': _configBuilder,
  'release': _releaseBuilder,
  'workspace': _workspaceBuilder,
  'surfaces': _surfacesBuilder,
  'feedback': _feedbackBuilder,
  'settings': _settingsBuilder,
};

Widget _dashboardBuilder(BuildContext context) => const DashboardScreen();
Widget _componentsBuilder(BuildContext context) =>
    const ComponentCatalogScreen();
Widget _runsBuilder(BuildContext context) => const RunsScreen();
Widget _tasksBuilder(BuildContext context) => const TasksScreen();
Widget _projectsBuilder(BuildContext context) => const ProjectsScreen();
Widget _mapperBuilder(BuildContext context) => const MapperScreen();
Widget _mcpBuilder(BuildContext context) => const McpScreen();
Widget _channelsBuilder(BuildContext context) => const ChannelsScreen();
Widget _secretsBuilder(BuildContext context) => const SecretsScreen();
Widget _configBuilder(BuildContext context) => const ConfigScreen();
Widget _releaseBuilder(BuildContext context) => const ReleaseScreen();
Widget _workspaceBuilder(BuildContext context) => const WorkspaceScreen();
Widget _surfacesBuilder(BuildContext context) => const SurfacesScreen();
Widget _feedbackBuilder(BuildContext context) => const FeedbackScreen();
Widget _settingsBuilder(BuildContext context) => const SettingsScreen();

String _navGroup(String key) => switch (key) {
      'dashboard' || 'projects' => 'Workspace',
      'agents' ||
      'skills' ||
      'bpmn' ||
      'dmn' ||
      'pipelines' ||
      'mapper' ||
      'components' =>
        'Build',
      'mcp' || 'channels' || 'secrets' => 'Connect',
      'runs' || 'tasks' => 'Operate',
      _ => 'Manage',
    };

/// Assembles the full nav list: Dashboard, then every installed plugin's
/// nav entry (Studio, Process Designer, Decision Tables, ...), then the
/// remaining fixed platform sections. This is the one place plugin
/// screens and platform screens are merged into a single ordered list.
List<StudioNavigationItem> buildStudioNavigationItems(\n  StudioPluginCatalog catalog,\n  StudioMode mode,\n) {
  final items = <StudioNavigationItem>[
    StudioNavigationItem(
      key: platformSectionDashboard.key,
      label: platformSectionDashboard.label,
      icon: platformSectionDashboard.icon,
      builder: _dashboardBuilder,
      group: 'Workspace',
    ),
  ];
  for (final entry in catalog.navigationEntriesForMode(mode.name)) {
    items.add(StudioNavigationItem(
        key: entry.key,
        label: entry.value.label,
        icon: entry.value.icon,
        builder: entry.value.builder,
        group: entry.value.group ?? _navGroup(entry.key),
        order: entry.value.order));
  }
  for (final s in platformSectionsAfterPlugins) {
    items.add(StudioNavigationItem(
        key: s.key,
        label: s.label,
        icon: s.icon,
        builder: _platformScreenBuilders[s.key]!,
        group: _navGroup(s.key)));
  }
  const groupOrder = ['Workspace', 'Build', 'Connect', 'Operate', 'Manage'];
  const destinationOrder = [
    'dashboard',
    'projects',
    'agents',
    'skills',
    'bpmn',
    'dmn',
    'pipelines',
    'mapper',
    'components',
    'mcp',
    'channels',
    'secrets',
    'runs',
    'tasks',
    'config',
    'release',
    'workspace',
    'surfaces',
    'feedback',
    'settings',
  ];
  return [
    for (final group in groupOrder)
      ...items.where((item) => item.group == group).toList()
        ..sort((a, b) {
          final ai = destinationOrder.indexOf(a.key);
          final bi = destinationOrder.indexOf(b.key);
          final ar = ai < 0 ? destinationOrder.length : ai;
          final br = bi < 0 ? destinationOrder.length : bi;
          return ar == br
              ? (a.order == b.order
                  ? a.label.compareTo(b.label)
                  : a.order.compareTo(b.order))
              : ar.compareTo(br);
        }),
    // Preserve third-party plugin destinations even if a future group is added.
    ...items.where((item) => !groupOrder.contains(item.group)),
  ];
}

