import 'package:flutter_test/flutter_test.dart';
import 'package:wy_schema/wy_schema.dart';

import 'package:wy_studio_core/studio/studio_helper.dart';

void main() {
  test(
      'saved-agent choices are project-labelled, current-project-first and deduplicated',
      () {
    final definitions = [
      const DefinitionSummary(
        kind: DefinitionKind.agent,
        id: 'shared-agent',
        name: 'Shared from another project',
        hasDraft: false,
        latestVersion: 1,
        projectId: 'other',
      ),
      const DefinitionSummary(
        kind: DefinitionKind.agent,
        id: 'agent-other',
        name: 'Zebra agent',
        hasDraft: true,
        latestVersion: 0,
        projectId: 'other',
      ),
      const DefinitionSummary(
        kind: DefinitionKind.agent,
        id: 'agent-current',
        name: 'Alpha agent',
        hasDraft: true,
        latestVersion: 0,
        projectId: 'current',
      ),
      const DefinitionSummary(
        kind: DefinitionKind.agent,
        id: 'shared-agent',
        name: 'Shared from current project',
        hasDraft: false,
        latestVersion: 1,
        projectId: 'current',
      ),
      const DefinitionSummary(
        kind: DefinitionKind.agent,
        id: 'agent-unassigned',
        name: 'Unassigned agent',
        hasDraft: false,
        latestVersion: 1,
      ),
      const DefinitionSummary(
        kind: DefinitionKind.skill,
        id: 'not-an-agent',
        name: 'A skill',
        hasDraft: false,
        latestVersion: 1,
        projectId: 'current',
      ),
    ];
    const projects = [
      Project(id: 'current', name: 'Current project'),
      Project(id: 'other', name: 'Other project'),
    ];

    final choices = agentBuilderChoices(
      definitions,
      projects,
      currentProject: 'current',
    );

    expect(choices.map((choice) => choice.id), [
      'agent-current',
      'shared-agent',
      'agent-other',
      'agent-unassigned',
    ]);
    expect(choices[0].projectName, 'Current project');
    expect(choices[1].name, 'Shared from current project');
    expect(choices[1].projectId, 'current');
    expect(choices[2].projectName, 'Other project');
    expect(choices[3].projectName, isNull);
  });

  test('missing project metadata falls back to the stable project ID', () {
    final choices = agentBuilderChoices(
      const [
        DefinitionSummary(
          kind: DefinitionKind.agent,
          id: 'orphaned-agent',
          name: 'Orphaned agent',
          hasDraft: false,
          latestVersion: 1,
          projectId: 'deleted-project',
        ),
      ],
      const [],
    );

    expect(choices.single.projectName, 'deleted-project');
  });
}
