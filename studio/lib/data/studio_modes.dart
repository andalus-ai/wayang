import 'package:flutter/material.dart';

import '../models/wayang.dart';
import 'workspace_model.dart';

/// What the person is building. A mode is a lens on the same workspace: it hides the sections that are not part of that work, it
/// never changes what the server stores or allows, and "all" shows everything.
enum StudioMode {
  all(
    label: 'Everything',
    tagline: 'The full workspace',
    description: 'Agents, processes, decisions and integrations side by side. Pick this if you mix them or are still exploring.',
    icon: Icons.apps_rounded,
    startKey: null,
    navKeys: null,
  ),
  agent(
    label: 'Agent builder',
    tagline: 'Agents, skills, tools',
    description: 'Write an agent, give it skills and tools (HTTP, MCP, connectors, knowledge) and try it. Release it as a service.',
    icon: Icons.smart_toy_outlined,
    startKey: 'agents',
    navKeys: {'agents', 'skills', 'mcp', 'channels', 'tasks'},
  ),
  process(
    label: 'Process & decisions',
    tagline: 'BPMN and DMN',
    description: 'Draw a business process, add decision tables and human tasks, and let agents or services do the steps.',
    icon: Icons.account_tree_outlined,
    startKey: 'bpmn',
    navKeys: {'bpmn', 'dmn', 'agents', 'tasks'},
  ),
  integration(
    label: 'Integration (EIP)',
    tagline: 'Pipelines, mapping, channels',
    description: 'Move and transform messages between systems: pipelines of EIP steps, field mapping, channels and connectors.',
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
  static const common = {'dashboard', 'projects', 'runs', 'secrets', 'config', 'workspace', 'feedback', 'settings'};

  /// Whether the section [key] is shown in this mode.
  bool shows(String key) => navKeys == null || common.contains(key) || navKeys!.contains(key);
}

/// A figure on the overview.
enum Kpi { processes, decisions, agents, skills, pipelines, runs, tasks }

/// The figures the overview shows in [mode], in order. Everything keeps the original four; each mode shows its own kinds, then runs.
/// [executes] false (a design-only server) drops the ones that need execution.
List<Kpi> overviewKpis(StudioMode mode, {bool executes = true}) {
  final all = switch (mode) {
    StudioMode.all => [Kpi.processes, Kpi.decisions, Kpi.agents, Kpi.tasks],
    StudioMode.agent => [Kpi.agents, Kpi.skills, Kpi.runs, Kpi.tasks],
    StudioMode.process => [Kpi.processes, Kpi.decisions, Kpi.runs, Kpi.tasks],
    StudioMode.integration => [Kpi.pipelines, Kpi.runs],
  };
  return [for (final k in all) if (executes || (k != Kpi.runs && k != Kpi.tasks)) k];
}

/// What the empty Runs screen says. Runs are process runs: an agent runs as an agent task and a pipeline as an EIP task inside a
/// process, so every mode points to the process designer; the text adds how the mode's own kind takes part.
({String description, String actionLabel, String navKey}) noRunsHint(StudioMode mode) => (
      description: switch (mode) {
        StudioMode.agent => 'Runs lists process runs. An agent runs as an agent task in a process: publish one that uses your agent, then start it.',
        StudioMode.integration => 'Runs lists process runs. A pipeline runs as an EIP task in a process: publish one that uses your pipeline, then start it.',
        StudioMode.process || StudioMode.all => 'Publish a process and start it.',
      },
      actionLabel: 'Open the process designer',
      navKey: 'bpmn',
    );

/// The mode named [name] (as stored by [StudioMode.name]), or null for anything else, so an old or edited value is ignored.
StudioMode? studioModeFromName(String? name) {
  if (name == null) return null;
  for (final m in StudioMode.values) {
    if (m.name == name) return m;
  }
  return null;
}

/// The steps for someone new, per mode: connect, make the first thing of this mode's kind, run it. Empty once all are done. A
/// design-only server ([executes] false) has no run step. [processes], [agents] and [pipelines] are how many exist.
List<FirstRunStep> firstRunStepsFor(
  StudioMode mode, {
  required bool connected,
  required int processes,
  required int agents,
  required int pipelines,
  required int runs,
  bool executes = true,
}) {
  final first = switch (mode) {
    StudioMode.agent => FirstRunStep('Create an agent', 'Open Agents, pick a model, write instructions and add tools.', agents > 0, 'agents'),
    StudioMode.integration => FirstRunStep('Build a pipeline', 'Open Pipelines and chain a first EIP flow, or start from a template.', pipelines > 0, 'pipelines'),
    StudioMode.process || StudioMode.all => FirstRunStep('Design a process', 'Open the process designer and draw a first flow.', processes > 0, 'bpmn'),
  };
  final steps = [
    FirstRunStep('Connect to a server', 'Set the API address and key in Settings.', connected, 'settings'),
    first,
    if (executes) FirstRunStep('Run it', 'Start a run and follow it in Runs.', runs > 0, 'runs'),
  ];
  return steps.every((s) => s.done) ? const [] : steps;
}

/// One step of the first-run guide on the overview.
class FirstRunStep {
  const FirstRunStep(this.title, this.detail, this.done, this.navKey);
  final String title;
  final String detail;
  final bool done;
  final String navKey;
}

// ---------------------------------------------------------------- templates

/// The modes a template belongs to: what the server says (`modes`), else a guess from the id of the templates the server ships. Empty
/// means "any mode". A guess never hides anything the person asks for: the gallery can always show every template.
Set<StudioMode> templateModes(TemplateInfo t) {
  if (t.modes.isNotEmpty) return {for (final m in StudioMode.values) if (t.modes.contains(m.name)) m};
  final id = t.id;
  if (id.startsWith('assistant-') || id.startsWith('daily-brief') || id.startsWith('knowledge-')) return {StudioMode.agent};
  if (id.startsWith('webhook-')) return {StudioMode.integration};
  return const {};
}

/// The group a template is listed under: what the server says (`category`), else a guess from its id.
String templateCategory(TemplateInfo t) {
  final c = t.category?.trim();
  if (c != null && c.isNotEmpty) return c;
  final id = t.id;
  if (id.startsWith('assistant-')) return 'Assistants';
  if (id.startsWith('daily-brief')) return 'Briefs';
  if (id.startsWith('knowledge-')) return 'Knowledge';
  if (id.startsWith('webhook-')) return 'Alerts';
  return 'Other';
}

/// The categories present in [all], in a stable order (alphabetical, "Other" last).
List<String> templateCategories(List<TemplateInfo> all) {
  final set = {for (final t in all) templateCategory(t)}.toList()
    ..sort((a, b) => a == 'Other' ? 1 : b == 'Other' ? -1 : a.compareTo(b));
  return set;
}

/// [all] narrowed by search text (name, description, id, category), a category, and the mode: with [mode] other than "all" and
/// [showAll] false only templates for that mode or for any mode remain.
List<TemplateInfo> filterTemplates(
  List<TemplateInfo> all, {
  String query = '',
  String? category,
  StudioMode mode = StudioMode.all,
  bool showAll = false,
}) {
  final q = query.trim().toLowerCase();
  return [
    for (final t in all)
      if ((category == null || templateCategory(t) == category) &&
          (showAll || mode == StudioMode.all || templateModes(t).isEmpty || templateModes(t).contains(mode)) &&
          (q.isEmpty ||
              t.name.toLowerCase().contains(q) ||
              t.description.toLowerCase().contains(q) ||
              t.id.toLowerCase().contains(q) ||
              templateCategory(t).toLowerCase().contains(q)))
        t,
  ];
}

/// How many templates [filterTemplates] hides only because of the mode (so the gallery can offer "show all N").
int hiddenByMode(List<TemplateInfo> all, {String query = '', String? category, required StudioMode mode}) =>
    filterTemplates(all, query: query, category: category, showAll: true).length -
    filterTemplates(all, query: query, category: category, mode: mode).length;

// ------------------------------------------------------------------- agents

/// A saved agent that a process can use, with the project it lives in.
class AgentChoice {
  const AgentChoice({required this.id, required this.name, this.projectId, this.projectName});
  final String id;
  final String name;
  final String? projectId;
  final String? projectName;

  /// "Name · Project", or just the name for an agent outside any project.
  String get label => projectName == null ? name : '$name · $projectName';
}

/// Every saved agent in [defs] (all projects), the current project's first, then by project name, then agent name. A project that
/// no longer exists keeps its id as its name; an agent without a project has none. A process refers to an agent by id alone, so when
/// two projects hold an agent with the same id only the first is listed (the current project's wins).
List<AgentChoice> agentChoices(List<DefinitionSummary> defs, List<Project> projects, {String? currentProject}) {
  final names = {for (final p in projects) p.id: p.name};
  final out = [
    for (final d in defs)
      if (d.kind == DefinitionKind.agent)
        AgentChoice(id: d.id, name: d.name, projectId: d.projectId, projectName: d.projectId == null ? null : names[d.projectId] ?? d.projectId),
  ];
  int rank(AgentChoice c) => currentProject != null && c.projectId == currentProject ? 0 : c.projectId == null ? 2 : 1;
  out.sort((a, b) {
    final r = rank(a).compareTo(rank(b));
    if (r != 0) return r;
    final p = (a.projectName ?? '').toLowerCase().compareTo((b.projectName ?? '').toLowerCase());
    return p != 0 ? p : a.name.toLowerCase().compareTo(b.name.toLowerCase());
  });
  final seen = <String>{};
  return [for (final c in out) if (seen.add(c.id)) c];
}
