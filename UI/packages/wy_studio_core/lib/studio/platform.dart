import 'package:material_ui/material_ui.dart';

import 'models/platform_section.dart';

const platformSectionDashboard = PlatformSection(
    key: 'dashboard', label: 'Overview', icon: Icons.space_dashboard_rounded);

/// Sections shown *after* the plugin entries, in order.
const platformSectionsAfterPlugins = [
  PlatformSection(
      key: 'components',
      label: 'Component Catalog',
      icon: Icons.widgets_outlined),
  PlatformSection(
      key: 'runs', label: 'Runs', icon: Icons.play_circle_outline_rounded),
  PlatformSection(key: 'tasks', label: 'Task inbox', icon: Icons.inbox_rounded),
  PlatformSection(
      key: 'projects', label: 'Projects', icon: Icons.folder_copy_rounded),
  PlatformSection(
      key: 'channels', label: 'Channels', icon: Icons.forum_rounded),
  PlatformSection(
      key: 'mapper', label: 'Mapper', icon: Icons.swap_horiz_rounded),
  PlatformSection(key: 'mcp', label: 'MCP servers', icon: Icons.hub_rounded),
  PlatformSection(key: 'secrets', label: 'Secrets', icon: Icons.key_rounded),
  PlatformSection(
      key: 'config', label: 'Configuration', icon: Icons.tune_rounded),
  PlatformSection(
      key: 'release', label: 'Release', icon: Icons.rocket_launch_outlined),
  PlatformSection(
      key: 'workspace', label: 'Workspace', icon: Icons.inventory_2_outlined),
  PlatformSection(
      key: 'surfaces',
      label: 'UI surfaces',
      icon: Icons.dashboard_customize_outlined),
  PlatformSection(
      key: 'feedback', label: 'Feedback', icon: Icons.feedback_outlined),
  PlatformSection(
      key: 'settings', label: 'Settings', icon: Icons.settings_rounded),
];
