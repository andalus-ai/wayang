import 'package:wy_schema/wy_schema.dart';

import 'package:wy_studio_core/studio/studio_modes.dart';

/// What a project holds: how many definitions of each kind. Definitions outside any project are counted under the key null.
class ProjectContents {
  const ProjectContents(this.counts);
  final Map<DefinitionKind, int> counts;

  int get total => counts.values.fold(0, (a, b) => a + b);
  bool get isEmpty => total == 0;
  int of(DefinitionKind k) => counts[k] ?? 0;

  /// "2 agents · 1 process", the kinds in a fixed order, or "Empty".
  String get summary {
    if (isEmpty) return 'Empty';
    return [
      for (final k in _order)
        if (of(k) > 0) '${of(k)} ${of(k) == 1 ? _singular[k] : _plural[k]}',
    ].join(' · ');
  }

  /// The section that suits opening this project: agents first, then processes, pipelines, decisions, skills; the overview if empty.
  String get openKey {
    for (final k in _order) {
      if (of(k) > 0) return _navKey[k]!;
    }
    return 'dashboard';
  }

  static const _order = [
    DefinitionKind.agent,
    DefinitionKind.process,
    DefinitionKind.pipeline,
    DefinitionKind.decision,
    DefinitionKind.skill
  ];
  static const _singular = {
    DefinitionKind.agent: 'agent',
    DefinitionKind.process: 'process',
    DefinitionKind.pipeline: 'pipeline',
    DefinitionKind.decision: 'decision',
    DefinitionKind.skill: 'skill',
  };
  static const _plural = {
    DefinitionKind.agent: 'agents',
    DefinitionKind.process: 'processes',
    DefinitionKind.pipeline: 'pipelines',
    DefinitionKind.decision: 'decisions',
    DefinitionKind.skill: 'skills',
  };
  static const _navKey = {
    DefinitionKind.agent: 'agents',
    DefinitionKind.process: 'bpmn',
    DefinitionKind.pipeline: 'pipelines',
    DefinitionKind.decision: 'dmn',
    DefinitionKind.skill: 'skills',
  };
}

/// Counts [defs] per project id (null for definitions in no project).
Map<String?, ProjectContents> projectContents(
    Iterable<DefinitionSummary> defs) {
  final counts = <String?, Map<DefinitionKind, int>>{};
  for (final d in defs) {
    final m = counts.putIfAbsent(d.projectId, () => {});
    m[d.kind] = (m[d.kind] ?? 0) + 1;
  }
  return {for (final e in counts.entries) e.key: ProjectContents(e.value)};
}

/// The mode to switch to when opening [section] from a project: the current one when it shows the section, otherwise "Everything"
/// (so opening never lands on a section the mode hides).
StudioMode modeForOpening(StudioMode current, String section) =>
    current.shows(section) ? current : StudioMode.all;
