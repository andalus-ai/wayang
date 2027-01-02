import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_core/wy_core.dart';
import 'package:wds/wds.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';
import 'package:wy_feedback_plugin/feedback/feedback_dialog.dart';
import 'package:wy_feedback_plugin/feedback/feedback_screen.dart';

import '../../registry.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/providers/sidebar_provider.dart';
import 'package:wy_studio_core/providers/settings_provider.dart';
import 'package:wy_studio_core/providers/run_provider.dart';
import 'package:wy_studio_runs/runs/execute_run_provider.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';
import 'package:wy_studio_core/studio/platform.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';
import 'package:wy_dashboard/dashboard/dashboard_screen.dart';
import '../components/component_catalog_screen.dart';
import '../projects/projects_screen.dart';
import 'package:wy_studio_runs/runs/runs_screen.dart';
import 'package:wy_internal_plugin/channels/channels_screen.dart';
import 'package:wy_mapper/mapper/mapper_screen.dart';
import 'go_to.dart';
import 'studio_page_host.dart';
import 'shell_layout.dart';
import 'mode_picker.dart';
import 'workspace_project_switcher.dart';
import 'package:wy_agent_plugin/mcp/mcp_screen.dart';
import 'package:wy_release/release/screens/config_screen.dart';
import 'package:wy_release/release/screens/release_screen.dart';
import 'package:wy_secret/secrets/secrets_screen.dart';
import '../workspace/workspace_screen.dart';
import '../settings/settings_screen.dart';
import '../surfaces/surfaces_screen.dart';
import '../tasks/tasks_screen.dart';

/// One entry in the assembled navigation — either a fixed platform section
/// or a plugin's [PluginNavEntry], unified so the rail/compact-nav/top-bar
/// don't need to know which.
class _NavItem {
  const _NavItem(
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
List<_NavItem> _buildNavItems(StudioPluginCatalog catalog, StudioMode mode) {
  final items = <_NavItem>[
    _NavItem(
      key: platformSectionDashboard.key,
      label: platformSectionDashboard.label,
      icon: platformSectionDashboard.icon,
      builder: _dashboardBuilder,
      group: 'Workspace',
    ),
  ];
  for (final entry in catalog.navigationEntriesForMode(mode.name)) {
    items.add(_NavItem(
        key: entry.key,
        label: entry.value.label,
        icon: entry.value.icon,
        builder: entry.value.builder,
        group: entry.value.group ?? _navGroup(entry.key),
        order: entry.value.order));
  }
  for (final s in platformSectionsAfterPlugins) {
    items.add(_NavItem(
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

class AppShell extends ConsumerWidget {
  const AppShell({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final catalog = ref.watch(studioPluginCatalogProvider);
    // Until the answer arrives (or when the server is older) everything is shown; a design-only server hides what it would refuse.
    final executes = ref
        .watch(executesProvider)
        .maybeWhen(data: (v) => v, orElse: () => true);
    final mode = ref.watch(effectiveModeProvider);
    final pluginNavKeys = {
      for (final entry in catalog.navigationEntriesForMode(mode.name))
        entry.key,
    };
    final navItems = _buildNavItems(catalog, mode)
        .where((n) => shouldShowStudioNavigationEntry(
              mode: mode,
              executes: executes,
              key: n.key,
              pluginContributed: pluginNavKeys.contains(n.key),
            ))
        .toList();
    final selectedKey = ref.watch(selectedNavKeyProvider);
    final selectedIndex = navItems.indexWhere((n) => n.key == selectedKey);
    final effectiveIndex = selectedIndex >= 0 ? selectedIndex : 0;

    final width = MediaQuery.sizeOf(context).width;
    final compact = StudioShellLayout.isCompact(width);
    final sidebarExpanded = ref.watch(sidebarExpandedProvider);
    final extended =
        StudioShellLayout.extendsNavigationRail(width, sidebarExpanded);

    ref.listen<StudioMode?>(studioModeProvider,
        (_, next) => writePreference(studioModePreferenceKey, next?.name));
    ref.listen<bool>(
        sidebarExpandedProvider,
        (_, next) => writePreference(
            sidebarExpandedPreferenceKey, next ? 'true' : 'false'));
    ref.listen<Set<String>>(unsavedEditorsProvider,
        (_, next) => setBrowserCloseGuard(hasUnsaved(next)));
    final goTo = [
      for (final n in navItems)
        GoToEntry(n.key, n.label, n.icon, group: n.group),
    ];
    void openGoTo() => showGoTo(context, ref, goTo);

    return withGoToShortcuts(
      onOpen: openGoTo,
      child: Focus(
        autofocus: true,
        child: Scaffold(
          body: Row(
            children: [
              if (!compact)
                WdsNavigationRail(
                  items: [
                    for (final item in navItems)
                      WdsNavigationItem(
                          key: item.key,
                          label: item.label,
                          icon: item.icon,
                          group: item.group)
                  ],
                  selectedKey: navItems[effectiveIndex].key,
                  extended: extended,
                  sectionLabel: 'Wayang Studio',
                  onSelected: (key) =>
                      ref.read(selectedNavKeyProvider.notifier).state = key,
                )
              else
                const SizedBox.shrink(),
              Expanded(
                child: Column(
                  children: [
                    _TopBar(
                      title: navItems[effectiveIndex].label,
                      selectedKey: navItems[effectiveIndex].key,
                      onGoTo: openGoTo,
                      compact: compact,
                      sidebarExpanded: sidebarExpanded,
                      navigationItems: navItems,
                      onNavigate: (key) =>
                          ref.read(selectedNavKeyProvider.notifier).state = key,
                      onToggleSidebar: () => ref
                          .read(sidebarExpandedProvider.notifier)
                          .state = !sidebarExpanded,
                    ),
                    Expanded(
                      child: StudioPageHost(
                        activeKey: navItems[effectiveIndex].key,
                        pages: [
                          for (final item in navItems)
                            StudioShellPage(
                              key: item.key,
                              builder: item.builder,
                            ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          bottomNavigationBar: compact
              ? WdsCompactNavigationBar(
                  items: [
                    for (final key in compactNavigationKeys(
                      mode,
                      activeKey: navItems[effectiveIndex].key,
                      availableKeys: navItems.map((item) => item.key),
                    ))
                      for (final item
                          in navItems.where((item) => item.key == key))
                        WdsNavigationItem(
                            key: item.key, label: item.label, icon: item.icon),
                  ],
                  selectedKey: navItems[effectiveIndex].key,
                  onSelected: (key) =>
                      ref.read(selectedNavKeyProvider.notifier).state = key,
                )
              : null,
        ),
      ),
    );
  }
}

/// Backward-compatible alias for the compact bottom navigation destinations.
List<String> compactKeys(StudioMode mode) => compactNavigationKeys(mode);

class _TopBar extends ConsumerWidget {
  const _TopBar({
    required this.title,
    required this.selectedKey,
    required this.onGoTo,
    required this.compact,
    required this.sidebarExpanded,
    required this.navigationItems,
    required this.onNavigate,
    required this.onToggleSidebar,
  });
  final String title;
  final String selectedKey;
  final VoidCallback onGoTo;
  final bool compact;
  final bool sidebarExpanded;
  final List<_NavItem> navigationItems;
  final ValueChanged<String> onNavigate;
  final VoidCallback onToggleSidebar;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final themeMode = ref.watch(themeModeProvider);

    return LayoutBuilder(
      builder: (context, constraints) {
        // The rail consumes part of the viewport on tablet-sized desktop
        // layouts. Base density on the actual toolbar width, not the window.
        final dense = constraints.maxWidth < 760;
        final compactModePicker = dense ||
            StudioShellLayout.usesCompactModePicker(
              MediaQuery.sizeOf(context).width,
            );
        final compactProjectSwitcher = dense ||
            !StudioShellLayout.showsProjectSwitcher(
              MediaQuery.sizeOf(context).width,
            );

        return Container(
          height: 58,
          padding: EdgeInsets.symmetric(horizontal: dense ? 8 : 20),
          decoration: BoxDecoration(
            border: Border(
              bottom: BorderSide(
                color: Theme.of(context).colorScheme.outlineVariant,
              ),
            ),
          ),
          child: Row(
            children: [
              if (StudioShellLayout.showsSidebarToggle(
                MediaQuery.sizeOf(context).width,
              ))
                IconButton(
                  tooltip:
                      sidebarExpanded ? 'Collapse sidebar' : 'Expand sidebar',
                  icon: Icon(
                    sidebarExpanded
                        ? Icons.menu_open_rounded
                        : Icons.menu_rounded,
                  ),
                  onPressed: onToggleSidebar,
                ),
              if (compact)
                PopupMenuButton<String>(
                  tooltip: 'All sections',
                  icon: const Icon(Icons.menu_rounded),
                  onSelected: onNavigate,
                  itemBuilder: (context) => [
                    for (final item in navigationItems)
                      PopupMenuItem<String>(
                        value: item.key,
                        child: Semantics(
                          selected: item.key == selectedKey,
                          child: Row(
                            children: [
                              Icon(item.icon, size: 18),
                              const SizedBox(width: 12),
                              Expanded(child: Text(item.label)),
                              if (item.key == selectedKey)
                                const Icon(Icons.check_rounded, size: 16),
                            ],
                          ),
                        ),
                      ),
                  ],
                ),
              Flexible(
                child: Text(
                  title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
              SizedBox(width: dense ? 4 : 10),
              ModeMenuButton(compact: compactModePicker),
              SizedBox(width: dense ? 4 : 10),
              Flexible(
                child: ConstrainedBox(
                  constraints: BoxConstraints(
                    maxWidth: compactProjectSwitcher ? 48 : 240,
                  ),
                  child: WorkspaceProjectSwitcher(
                    compact: compactProjectSwitcher,
                  ),
                ),
              ),
              const Spacer(),
              IconButton(
                tooltip: 'Go to… (Ctrl/Cmd+K)',
                onPressed: onGoTo,
                icon: const Icon(Icons.search_rounded),
              ),
              if (dense ||
                  StudioShellLayout.usesCompactModePicker(
                    MediaQuery.sizeOf(context).width,
                  ))
                PopupMenuButton<String>(
                  tooltip: 'More options',
                  icon: const Icon(Icons.more_horiz_rounded),
                  onSelected: (value) {
                    if (value == 'feedback') {
                      showFeedbackDialog(
                        context,
                        error: ref.read(lastErrorProvider),
                      );
                    } else if (value == 'theme') {
                      ref.read(themeModeProvider.notifier).state =
                          themeMode == ThemeMode.dark
                              ? ThemeMode.light
                              : ThemeMode.dark;
                    }
                  },
                  itemBuilder: (context) => [
                    const PopupMenuItem(
                      value: 'feedback',
                      child: Text('Send feedback'),
                    ),
                    PopupMenuItem(
                      value: 'theme',
                      child: Text(
                        themeMode == ThemeMode.dark
                            ? 'Switch to light theme'
                            : 'Switch to dark theme',
                      ),
                    ),
                  ],
                )
              else ...[
                Builder(
                  builder: (context) {
                    final caught = ref.watch(lastErrorProvider);
                    return IconButton(
                      tooltip: caught == null
                          ? 'Send feedback'
                          : 'Something went wrong: report it',
                      icon: Icon(
                        caught == null
                            ? Icons.feedback_outlined
                            : Icons.report_problem_rounded,
                        size: 19,
                        color: caught == null ? null : AppColors.danger,
                      ),
                      onPressed: () => showFeedbackDialog(
                        context,
                        error: caught,
                      ),
                    );
                  },
                ),
                IconButton(
                  tooltip: 'Toggle theme',
                  icon: Icon(
                    themeMode == ThemeMode.dark
                        ? Icons.dark_mode_rounded
                        : Icons.light_mode_rounded,
                    size: 19,
                  ),
                  onPressed: () => ref.read(themeModeProvider.notifier).state =
                      themeMode == ThemeMode.dark
                          ? ThemeMode.light
                          : ThemeMode.dark,
                ),
              ],
            ],
          ),
        );
      },
    );
  }
}
