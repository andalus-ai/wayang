import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/studio/studio_modes.dart';
import 'package:wayang_studio/features/studio/studio_helper.dart';
import 'package:wayang_studio/features/release/models/template_info.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wayang_studio/features/release/services/release_service.dart';
import 'package:wayang_studio/features/studio/kpi.dart';

TemplateInfo _t(String id,
        {String name = '',
        String description = '',
        String? category,
        List<String> modes = const []}) =>
    TemplateInfo(
        id: id,
        name: name.isEmpty ? id : name,
        description: description,
        params: const [],
        secrets: const [],
        category: category,
        modes: modes);

DefinitionSummary _agent(String id, {String? name, String? project}) =>
    DefinitionSummary(
        kind: DefinitionKind.agent,
        id: id,
        name: name ?? id,
        hasDraft: false,
        latestVersion: 1,
        projectId: project);

void main() {
  group('modes', () {
    test('everything shows every section', () {
      for (final k in [
        'agents',
        'bpmn',
        'dmn',
        'pipelines',
        'mapper',
        'anything'
      ]) {
        expect(StudioMode.all.shows(k), isTrue);
      }
    });

    test(
        'a mode hides the sections of the other modes but keeps the common ones',
        () {
      expect(StudioMode.agent.shows('agents'), isTrue);
      expect(StudioMode.agent.shows('skills'), isTrue);
      expect(StudioMode.agent.shows('bpmn'), isFalse);
      expect(StudioMode.agent.shows('mapper'), isFalse);
      expect(StudioMode.process.shows('bpmn'), isTrue);
      expect(StudioMode.process.shows('dmn'), isTrue);
      expect(StudioMode.process.shows('pipelines'), isFalse);
      expect(StudioMode.integration.shows('pipelines'), isTrue);
      expect(StudioMode.integration.shows('mapper'), isTrue);
      expect(StudioMode.integration.shows('dmn'), isFalse);
      for (final m in StudioMode.values) {
        for (final k in StudioMode.common) {
          expect(m.shows(k), isTrue, reason: '${m.name} keeps $k');
        }
      }
    });

    test('the start section of a mode is shown in that mode', () {
      for (final m in StudioMode.values) {
        final k = m.startKey;
        if (k != null) expect(m.shows(k), isTrue, reason: m.name);
      }
    });

    test('a stored mode name maps back, and anything else is ignored', () {
      for (final m in StudioMode.values) {
        expect(studioModeFromName(m.name), m);
      }
      expect(studioModeFromName(null), isNull);
      expect(studioModeFromName(''), isNull);
      expect(studioModeFromName('Agent'), isNull);
      expect(studioModeFromName('nonsense'), isNull);
    });

    test('every mode has a label, a tagline and a description', () {
      for (final m in StudioMode.values) {
        expect(m.label, isNotEmpty);
        expect(m.tagline, isNotEmpty);
        expect(m.description, isNotEmpty);
      }
    });
  });

  group('overview figures', () {
    test('everything keeps the original four, each mode shows its own kinds',
        () {
      expect(overviewKpis(StudioMode.all),
          [Kpi.processes, Kpi.decisions, Kpi.agents, Kpi.tasks]);
      expect(overviewKpis(StudioMode.agent),
          [Kpi.agents, Kpi.skills, Kpi.runs, Kpi.tasks]);
      expect(overviewKpis(StudioMode.process),
          [Kpi.processes, Kpi.decisions, Kpi.runs, Kpi.tasks]);
      expect(overviewKpis(StudioMode.integration), [Kpi.pipelines, Kpi.runs]);
    });

    test('a design-only server drops runs and tasks', () {
      expect(overviewKpis(StudioMode.agent, executes: false),
          [Kpi.agents, Kpi.skills]);
      expect(overviewKpis(StudioMode.integration, executes: false),
          [Kpi.pipelines]);
      expect(overviewKpis(StudioMode.all, executes: false),
          [Kpi.processes, Kpi.decisions, Kpi.agents]);
    });
  });

  test(
      'the empty Runs hint always points to the process designer and names the mode\'s part',
      () {
    for (final m in StudioMode.values) {
      expect(noRunsHint(m).navKey, 'bpmn');
      expect(noRunsHint(m).description, isNotEmpty);
    }
    expect(noRunsHint(StudioMode.agent).description, contains('agent task'));
    expect(
        noRunsHint(StudioMode.integration).description, contains('EIP task'));
    expect(noRunsHint(StudioMode.process).description,
        'Publish a process and start it.');
  });

  group('first run steps per mode', () {
    List<String> keys(StudioMode m,
            {int processes = 0,
            int agents = 0,
            int pipelines = 0,
            int runs = 0,
            bool connected = true,
            bool executes = true}) =>
        firstRunStepsFor(m,
                connected: connected,
                processes: processes,
                agents: agents,
                pipelines: pipelines,
                runs: runs,
                executes: executes)
            .map((s) => s.navKey)
            .toList();

    test('each mode asks for its own first thing', () {
      expect(keys(StudioMode.agent), ['settings', 'agents', 'runs']);
      expect(keys(StudioMode.process), ['settings', 'bpmn', 'runs']);
      expect(keys(StudioMode.integration), ['settings', 'pipelines', 'runs']);
      expect(keys(StudioMode.all), ['settings', 'bpmn', 'runs']);
    });

    test('progress counts the mode\'s own kind only', () {
      expect(
          firstRunStepsFor(StudioMode.agent,
                  connected: true,
                  processes: 3,
                  agents: 0,
                  pipelines: 0,
                  runs: 0)
              .map((s) => s.done),
          [true, false, false]);
      expect(
          firstRunStepsFor(StudioMode.agent,
                  connected: true,
                  processes: 0,
                  agents: 1,
                  pipelines: 0,
                  runs: 0)
              .map((s) => s.done),
          [true, true, false]);
      expect(
          firstRunStepsFor(StudioMode.integration,
                  connected: true,
                  processes: 0,
                  agents: 5,
                  pipelines: 0,
                  runs: 0)
              .map((s) => s.done),
          [true, false, false]);
    });

    test(
        'the guide disappears when done, and a design-only server has no run step',
        () {
      expect(keys(StudioMode.agent, agents: 1, runs: 1), isEmpty);
      expect(
          keys(StudioMode.integration, pipelines: 1, executes: false), isEmpty);
      expect(keys(StudioMode.agent, executes: false), ['settings', 'agents']);
    });
  });

  group('templates', () {
    test('the server\'s own category and modes win over the guess from the id',
        () {
      final t = _t('assistant-telegram',
          category: 'Chat', modes: ['process', 'nonsense']);
      expect(templateCategory(t), 'Chat');
      expect(templateModes(t), {StudioMode.process});
    });

    test('the shipped templates are grouped by id', () {
      expect(templateCategory(_t('assistant-slack')), 'Assistants');
      expect(templateCategory(_t('daily-brief-telegram')), 'Briefs');
      expect(templateCategory(_t('knowledge-assistant')), 'Knowledge');
      expect(templateCategory(_t('webhook-alert-slack')), 'Alerts');
      expect(templateCategory(_t('something-new')), 'Other');
      expect(templateModes(_t('assistant-slack')), {StudioMode.agent});
      expect(
          templateModes(_t('webhook-alert-slack')), {StudioMode.integration});
      expect(templateModes(_t('something-new')), isEmpty);
    });

    test('a blank server category falls back to the guess', () {
      expect(templateCategory(_t('webhook-alert-slack', category: '  ')),
          'Alerts');
    });

    test(
        'fromJson reads the optional category and modes and ignores bad shapes',
        () {
      final t = TemplateInfo.fromJson({
        'id': 'x',
        'name': 'X',
        'category': 'Ops',
        'modes': ['agent', 3]
      });
      expect(t.category, 'Ops');
      expect(t.modes, ['agent', '3']);
      final bad = TemplateInfo.fromJson(
          {'id': 'y', 'name': 'Y', 'category': 5, 'modes': 'agent'});
      expect(bad.category, isNull);
      expect(bad.modes, isEmpty);
    });

    final all = [
      _t('assistant-telegram',
          name: 'Personal assistant on Telegram',
          description: 'chat with an agent'),
      _t('daily-brief-slack',
          name: 'Daily brief on Slack', description: 'a morning summary'),
      _t('webhook-alert-slack',
          name: 'Webhook alert to Slack', description: 'forwards alerts'),
      _t('custom-thing', name: 'Custom thing', description: 'for any mode'),
    ];

    test('categories are sorted with Other last', () {
      expect(
          templateCategories(all), ['Alerts', 'Assistants', 'Briefs', 'Other']);
    });

    test('everything shows all, a mode keeps its own and the unclassified', () {
      expect(filterTemplates(all).length, 4);
      expect(filterTemplates(all, mode: StudioMode.agent).map((t) => t.id),
          ['assistant-telegram', 'daily-brief-slack', 'custom-thing']);
      expect(
          filterTemplates(all, mode: StudioMode.integration).map((t) => t.id),
          ['webhook-alert-slack', 'custom-thing']);
      expect(filterTemplates(all, mode: StudioMode.process).map((t) => t.id),
          ['custom-thing']);
      expect(
          filterTemplates(all, mode: StudioMode.process, showAll: true).length,
          4);
    });

    test(
        'search matches name, description, id and category, ignoring case and blanks',
        () {
      expect(filterTemplates(all, query: 'MORNING').map((t) => t.id),
          ['daily-brief-slack']);
      expect(filterTemplates(all, query: 'webhook').map((t) => t.id),
          ['webhook-alert-slack']);
      expect(filterTemplates(all, query: 'briefs').map((t) => t.id),
          ['daily-brief-slack']);
      expect(filterTemplates(all, query: '   ').length, 4);
      expect(filterTemplates(all, query: 'zzz'), isEmpty);
    });

    test(
        'category and search combine, and the hidden count is what the mode removed',
        () {
      expect(
          filterTemplates(all, category: 'Alerts', query: 'slack')
              .map((t) => t.id),
          ['webhook-alert-slack']);
      expect(filterTemplates(all, category: 'Alerts', mode: StudioMode.agent),
          isEmpty);
      expect(hiddenByMode(all, mode: StudioMode.agent), 1);
      expect(hiddenByMode(all, mode: StudioMode.process), 3);
      expect(hiddenByMode(all, mode: StudioMode.all), 0);
      expect(hiddenByMode(all, mode: StudioMode.agent, category: 'Alerts'), 1);
    });
  });

  group('agent choices', () {
    const projects = [
      Project(id: 'p1', name: 'Billing'),
      Project(id: 'p2', name: 'Alpha')
    ];

    test(
        'the current project first, then by project and name, loose agents last',
        () {
      final list = agentChoices([
        _agent('z', name: 'Zed', project: 'p1'),
        _agent('a', name: 'Ann', project: 'p2'),
        _agent('l', name: 'Loose'),
        _agent('b', name: 'Bob', project: 'p1'),
      ], projects, currentProject: 'p1');
      expect(list.map((c) => c.id), ['b', 'z', 'a', 'l']);
      expect(list.map((c) => c.label),
          ['Bob · Billing', 'Zed · Billing', 'Ann · Alpha', 'Loose']);
    });

    test('without a current project the projects are alphabetical', () {
      final list = agentChoices(
          [_agent('b', project: 'p1'), _agent('a', project: 'p2')], projects);
      expect(list.map((c) => c.id), ['a', 'b']);
    });

    test(
        'an unknown project keeps its id as the name and non-agents are ignored',
        () {
      final list = agentChoices([
        _agent('x', name: 'X', project: 'gone'),
        const DefinitionSummary(
            kind: DefinitionKind.process,
            id: 'proc',
            name: 'Proc',
            hasDraft: false,
            latestVersion: 1),
      ], projects);
      expect(list.map((c) => c.label), ['X · gone']);
    });

    test('an id held by two projects is listed once, the current project\'s',
        () {
      final list = agentChoices([
        _agent('dup', name: 'Dup A', project: 'p2'),
        _agent('dup', name: 'Dup B', project: 'p1')
      ], projects, currentProject: 'p1');
      expect(list.length, 1);
      expect(list.single.label, 'Dup B · Billing');
    });
  });
}
