import 'package:material_ui/material_ui.dart';

/// What the person is building. A mode is a lens on the same workspace: it hides the sections that are not part of that work, it
/// never changes what the server stores or allows, and "all" shows everything.
enum StudioMode {
  all(
    label: 'Everything',
    tagline: 'The full workspace',
    description:
        'Agents, processes, decisions and integrations side by side. Pick this if you mix them or are still exploring.',
    icon: Icons.apps_rounded,
    startKey: null,
    navKeys: null,
  ),
  agent(
    label: 'Agent builder',
    tagline: 'Agents, skills, tools',
    description:
        'Write an agent, give it skills and tools (HTTP, MCP, connectors, knowledge) and try it. Release it as a service.',
    icon: Icons.smart_toy_outlined,
    startKey: 'agents',
    navKeys: {'agents', 'skills', 'mcp', 'channels', 'tasks'},
  ),
  process(
    label: 'Process & decisions',
    tagline: 'BPMN and DMN',
    description:
        'Draw a business process, add decision tables and human tasks, and let agents or services do the steps.',
    icon: Icons.account_tree_outlined,
    startKey: 'bpmn',
    navKeys: {'bpmn', 'dmn', 'agents', 'tasks'},
  ),
  integration(
    label: 'Integration (EIP)',
    tagline: 'Pipelines, mapping, channels',
    description:
        'Move and transform messages between systems: pipelines of EIP steps, field mapping, channels and connectors.',
    icon: Icons.swap_horiz_rounded,
    startKey: 'pipelines',
    navKeys: {'pipelines', 'mapper', 'channels', 'mcp', 'components'},
  );

  const StudioMode({
    required this.label,
    required this.tagline,
    required this.description,
    required this.icon,
    required this.startKey,
    required this.navKeys,
  });

  final String label;
  final String tagline;
  final String description;
  final IconData icon;

  /// The section to open first when this mode is chosen (null: stay on the overview).
  final String? startKey;

  /// The sections specific to this mode; null means every section.
  final Set<String>? navKeys;

  /// Sections every mode keeps: where work lives and runs, secrets, settings.
  static const common = {
    'dashboard',
    'projects',
    'runs',
    'secrets',
    'config',
    'release',
    'workspace',
    'feedback',
    'settings'
  };

  /// Whether the section [key] is shown in this mode.
  bool shows(String key) =>
      navKeys == null || common.contains(key) || navKeys!.contains(key);
}
