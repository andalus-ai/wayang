import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/projects/project_contents.dart';
import 'package:wayang_studio/features/studio/studio_modes.dart';
import 'package:wayang_studio/models/wayang.dart';

DefinitionSummary _d(DefinitionKind k, String id, String? project) =>
    DefinitionSummary(
        kind: k,
        id: id,
        name: id,
        hasDraft: false,
        latestVersion: 1,
        projectId: project);

void main() {
  test('definitions are counted per project and per kind', () {
    final m = projectContents([
      _d(DefinitionKind.agent, 'a1', 'p1'),
      _d(DefinitionKind.agent, 'a2', 'p1'),
      _d(DefinitionKind.process, 'x', 'p1'),
      _d(DefinitionKind.pipeline, 'pl', 'p2'),
      _d(DefinitionKind.agent, 'loose', null),
    ]);
    expect(m['p1']!.of(DefinitionKind.agent), 2);
    expect(m['p1']!.of(DefinitionKind.process), 1);
    expect(m['p1']!.total, 3);
    expect(m['p2']!.total, 1);
    expect(m[null]!.total, 1);
    expect(m['none'], isNull);
  });

  test('the summary lists the kinds in a fixed order with singular and plural',
      () {
    final c = projectContents([
      _d(DefinitionKind.skill, 's', 'p'),
      _d(DefinitionKind.process, 'x', 'p'),
      _d(DefinitionKind.process, 'y', 'p'),
      _d(DefinitionKind.agent, 'a', 'p'),
    ])['p']!;
    expect(c.summary, '1 agent · 2 processes · 1 skill');
    expect(const ProjectContents({}).summary, 'Empty');
    expect(const ProjectContents({DefinitionKind.agent: 0}).summary, 'Empty');
  });

  test(
      'opening goes to agents, then processes, pipelines, decisions, skills, else the overview',
      () {
    String key(Map<DefinitionKind, int> c) => ProjectContents(c).openKey;
    expect(key({DefinitionKind.agent: 1, DefinitionKind.process: 5}), 'agents');
    expect(
        key({DefinitionKind.process: 1, DefinitionKind.pipeline: 1}), 'bpmn');
    expect(key({DefinitionKind.pipeline: 1, DefinitionKind.decision: 1}),
        'pipelines');
    expect(key({DefinitionKind.decision: 1, DefinitionKind.skill: 1}), 'dmn');
    expect(key({DefinitionKind.skill: 1}), 'skills');
    expect(key({}), 'dashboard');
  });

  test('opening keeps the mode unless it hides the section', () {
    expect(modeForOpening(StudioMode.all, 'agents'), StudioMode.all);
    expect(modeForOpening(StudioMode.agent, 'agents'), StudioMode.agent);
    expect(modeForOpening(StudioMode.agent, 'bpmn'), StudioMode.all);
    expect(modeForOpening(StudioMode.process, 'pipelines'), StudioMode.all);
    expect(modeForOpening(StudioMode.process, 'dashboard'), StudioMode.process);
  });
}
