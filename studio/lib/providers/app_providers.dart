import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../core/preferences.dart';
import '../data/agent_form.dart';
import '../data/api_client.dart';
import '../data/feedback_model.dart';
import '../data/wayang_repository.dart';
import '../data/project_contents.dart';
import '../data/studio_modes.dart';
import '../data/workspace_model.dart';
import '../models/wayang.dart';

/// Where the API lives. Build with `--dart-define=WAYANG_API=https://wayang.example.com` to preset it; the token
/// is entered in Settings and kept in memory only (reloading the page asks again).
const _defaultApi = String.fromEnvironment('WAYANG_API', defaultValue: 'http://localhost:8080');

final apiConfigProvider = StateProvider<ApiConfig>((ref) => const ApiConfig(baseUrl: _defaultApi));

/// The single seam between the UI and the server.
final repositoryProvider = Provider<WayangRepository>((ref) {
  return WayangRepository(ApiClient(ref.watch(apiConfigProvider)));
});

/// The node catalog drives the palette and the schema-based property forms.
final nodeCatalogProvider = FutureProvider<List<NodeCatalogEntry>>((ref) {
  return ref.watch(repositoryProvider).nodeCatalog();
});

/// False on a design-only server: Studio then hides the run, task and timer screens (the server would refuse them with 409).
final executesProvider = FutureProvider<bool>((ref) => ref.watch(repositoryProvider).executes());

/// Optional project filter for the explorers (null = all).
final activeProjectIdProvider = StateProvider<String?>((ref) => null);

/// What the person is building (see [StudioMode]); null until they choose, which shows the welcome and every section. Remembered in
/// this browser only (the mode name under `wayang.mode`, written by the shell); nothing is stored on the server.
final studioModeProvider = StateProvider<StudioMode?>((ref) => studioModeFromName(readPreference(studioModePreferenceKey)));

const studioModePreferenceKey = 'mode';

/// The mode that decides which sections show: the choice, or everything before one is made.
final effectiveModeProvider = Provider<StudioMode>((ref) => ref.watch(studioModeProvider) ?? StudioMode.all);

/// Every saved agent in every project, for choosing the agent a process step runs. Deliberately ignores the project filter: an agent
/// saved in another project is a valid choice.
final agentChoicesProvider = FutureProvider.autoDispose<List<AgentChoice>>((ref) async {
  final repo = ref.watch(repositoryProvider);
  final defs = await repo.listDefinitions(DefinitionKind.agent);
  final projects = await repo.listProjects().catchError((Object _) => <Project>[]);
  return agentChoices(defs, projects, currentProject: ref.watch(activeProjectIdProvider));
});

/// What each project holds, from the definition lists of every kind. A kind that cannot be listed counts as none, so one failing
/// request does not hide the rest.
final projectContentsProvider = FutureProvider.autoDispose<Map<String?, ProjectContents>>((ref) async {
  final repo = ref.watch(repositoryProvider);
  final lists = await Future.wait([
    for (final k in DefinitionKind.values) repo.listDefinitions(k).catchError((Object _) => <DefinitionSummary>[]),
  ]);
  return projectContents([for (final l in lists) ...l]);
});

/// A process another screen wants started: the Runs screen opens its start dialog with this process chosen, then clears it.
final startRunRequestProvider = StateProvider<String?>((ref) => null);

final templatesProvider = FutureProvider.autoDispose<List<TemplateInfo>>((ref) => ref.watch(repositoryProvider).listTemplates());

final projectsProvider = FutureProvider.autoDispose<List<Project>>((ref) {
  return ref.watch(repositoryProvider).listProjects();
});

/// Definition summaries per kind (honouring the project filter).
final definitionsProvider = FutureProvider.autoDispose.family<List<DefinitionSummary>, DefinitionKind>((ref, kind) {
  final project = ref.watch(activeProjectIdProvider);
  return ref.watch(repositoryProvider).listDefinitions(kind, projectId: project);
});

/// The server's tool types; the types this Studio knows when the server has no tool catalog (an older server) or cannot be reached.
final toolTypesProvider = FutureProvider.autoDispose<List<ToolTypeInfo>>((ref) async {
  try {
    final types = await ref.watch(repositoryProvider).toolTypes();
    if (types.isNotEmpty) return types;
  } catch (_) {}
  return fallbackToolTypes();
});

/// Tools already defined by published or draft agents and skills (at most 25 of each), for reuse in the skill and agent forms.
/// A document that cannot be loaded is skipped: this is a convenience, never a blocker.
final reusableToolsProvider = FutureProvider.autoDispose<List<ReusableTool>>((ref) async {
  final repo = ref.watch(repositoryProvider);
  final docs = <String, Map<String, dynamic>>{};
  for (final kind in [DefinitionKind.skill, DefinitionKind.agent]) {
    final list = await repo.listDefinitions(kind, projectId: ref.watch(activeProjectIdProvider)).catchError((Object _) => <DefinitionSummary>[]);
    for (final s in list.take(25)) {
      try {
        docs['${kind.path} ${s.id}'] = (await repo.loadForEditing(kind, s.id)).document;
      } catch (_) {}
    }
  }
  return reusableTools(docs);
});

/// A fixed, platform-level navigation section. Plugin-owned sections (Process Designer, Decision Tables, Agents)
/// come from `plugins/registry.dart` and are merged in by the shell.
class PlatformSection {
  const PlatformSection({required this.key, required this.label, required this.icon});
  final String key;
  final String label;
  final IconData icon;
}

const platformSectionDashboard = PlatformSection(key: 'dashboard', label: 'Overview', icon: Icons.space_dashboard_rounded);

/// Sections shown *after* the plugin entries, in order.
const platformSectionsAfterPlugins = [
  PlatformSection(key: 'components', label: 'Component Catalog', icon: Icons.widgets_outlined),
  PlatformSection(key: 'runs', label: 'Runs', icon: Icons.play_circle_outline_rounded),
  PlatformSection(key: 'tasks', label: 'Task inbox', icon: Icons.inbox_rounded),
  PlatformSection(key: 'projects', label: 'Projects', icon: Icons.folder_copy_rounded),
  PlatformSection(key: 'channels', label: 'Channels', icon: Icons.forum_rounded),
  PlatformSection(key: 'mapper', label: 'Mapper', icon: Icons.swap_horiz_rounded),
  PlatformSection(key: 'mcp', label: 'MCP servers', icon: Icons.hub_rounded),
  PlatformSection(key: 'secrets', label: 'Secrets', icon: Icons.key_rounded),
  PlatformSection(key: 'config', label: 'Configuration', icon: Icons.tune_rounded),
  PlatformSection(key: 'workspace', label: 'Workspace', icon: Icons.inventory_2_outlined),
  PlatformSection(key: 'surfaces', label: 'UI surfaces', icon: Icons.dashboard_customize_outlined),
  PlatformSection(key: 'feedback', label: 'Feedback', icon: Icons.feedback_outlined),
  PlatformSection(key: 'settings', label: 'Settings', icon: Icons.settings_rounded),
];

/// The nav key of the section currently shown: a [PlatformSection.key] or a plugin's id.
final selectedNavKeyProvider = StateProvider<String>((ref) => platformSectionDashboard.key);

/// Light is the default workspace appearance; users can switch to dark mode.
final themeModeProvider = StateProvider<ThemeMode>((ref) => ThemeMode.light);

/// Whether the desktop navigation rail shows labels. Persisted as a non-sensitive browser preference.
const sidebarExpandedPreferenceKey = 'sidebar.expanded';
final sidebarExpandedProvider = StateProvider<bool>((ref) => readPreference(sidebarExpandedPreferenceKey) != 'false');


/// Reusable runtime component contracts exposed by the active Wayang profile.
final componentCatalogProvider = FutureProvider<List<ComponentCatalogEntry>>((ref) {
  return ref.watch(repositoryProvider).componentCatalog();
});


/// Recent executions and pending human/timer/message work for the Compose overview.
final runsProvider = FutureProvider.autoDispose<List<RunView>>((ref) {
  return ref.watch(repositoryProvider).listRuns(limit: 50);
});

final tasksProvider = FutureProvider.autoDispose<List<TaskView>>((ref) {
  return ref.watch(repositoryProvider).listTasks(limit: 100);
});

/// Run selected from dashboard activity or the Runs explorer.
final selectedRunIdProvider = StateProvider<String?>((ref) => null);

/// The last error the app caught itself (null until one happens, or after it was reported or dismissed). Never sent without the person's say.
final lastErrorProvider = StateProvider<CapturedError?>((ref) => null);
