import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';
import 'package:wayang_studio/features/projects/projects_screen.dart';
import 'package:wds/wds.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wayang_studio/features/projects/provider/project_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';

/// A repository that never touches the network: it keeps projects in memory and records what the screen asked for.
class _FakeRepo extends WayangRepository {
  _FakeRepo(this.projects)
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));

  final List<Project> projects;
  final created = <String>[];

  @override
  Future<List<Project>> listProjects() async => List.of(projects);

  List<DefinitionSummary> definitions = const [];

  @override
  Future<List<DefinitionSummary>> listDefinitions(DefinitionKind kind,
          {String? projectId}) async =>
      [
        for (final d in definitions)
          if (d.kind == kind) d
      ];

  @override
  Future<Project> createProject(String name, {String? description}) async {
    created.add(name);
    final p = Project(id: 'p${created.length}', name: name);
    projects.add(p);
    return p;
  }
}

class _DelayedDeleteRepo extends _FakeRepo {
  _DelayedDeleteRepo(super.projects);

  final deleteCompleter = Completer<void>();

  @override
  Future<void> deleteProject(String id) async {
    await deleteCompleter.future;
    projects.removeWhere((project) => project.id == id);
  }
}

Future<void> _pump(WidgetTester tester, _FakeRepo repo) async {
  await tester.pumpWidget(ProviderScope(
    overrides: [repositoryProvider.overrideWithValue(repo)],
    child: const MaterialApp(home: Scaffold(body: ProjectsScreen())),
  ));
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('the icon-only buttons of a project row say what they do',
      (tester) async {
    await _pump(tester, _FakeRepo([const Project(id: 'a', name: 'Billing')]));
    expect(find.byTooltip('Rename project'), findsOneWidget);
    expect(find.byTooltip('Delete project'), findsOneWidget);
  });

  testWidgets('no projects shows the empty state', (tester) async {
    await _pump(tester, _FakeRepo([]));
    expect(find.text('No projects yet'), findsOneWidget);
  });

  testWidgets(
      'the name dialog refuses a blank name and a duplicate, then creates one',
      (tester) async {
    final repo = _FakeRepo([const Project(id: 'a', name: 'Billing')]);
    await _pump(tester, repo);

    await tester.tap(find.text('New project').first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.text('Enter a name.'), findsOneWidget);

    await tester.enterText(
        find.descendant(
            of: find.byType(AlertDialog), matching: find.byType(TextField)),
        ' billing ');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(find.text('Another project already has this name.'), findsOneWidget);
    expect(repo.created, isEmpty);

    await tester.enterText(
        find.descendant(
            of: find.byType(AlertDialog), matching: find.byType(TextField)),
        'Support');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(repo.created, ['Support']);
    expect(find.text('Support'), findsOneWidget,
        reason: 'the list reloads and the dialog is gone');
  });

  testWidgets('projects catalog uses WDS table and keeps project row actions',
      (tester) async {
    await _pump(
        tester,
        _FakeRepo([
          const Project(id: 'a', name: 'Billing', description: 'Invoices')
        ]));
    expect(find.byType(WdsDataTable<Project>), findsOneWidget);
    expect(find.text('Billing'), findsOneWidget);
    expect(find.byTooltip('Rename project'), findsOneWidget);
    expect(find.byTooltip('Delete project'), findsOneWidget);
  });

  testWidgets(
      'project search filters the visible catalog without changing project data',
      (tester) async {
    await _pump(
        tester,
        _FakeRepo([
          const Project(id: 'a', name: 'Billing', description: 'Invoices'),
          const Project(id: 'b', name: 'Support', description: 'Customer care'),
        ]));
    await tester.enterText(
        find
            .descendant(
                of: find.byType(WdsSearchField),
                matching: find.byType(TextField))
            .first,
        'support customer');
    await tester.pumpAndSettle();
    expect(find.text('Support'), findsOneWidget);
    expect(find.text('Billing'), findsNothing);
    expect(find.byType(WdsDataTable<Project>), findsOneWidget);
  });

  test('project search matches all terms across name, id and description', () {
    final projects = [
      const Project(
          id: 'billing-prod',
          name: 'Billing',
          description: 'Invoices and payments'),
      const Project(
          id: 'support', name: 'Customer Care', description: 'Support queue'),
    ];
    expect(filterProjects(projects, 'billing invoices'), [projects.first]);
    expect(filterProjects(projects, 'support queue'), [projects.last]);
    expect(filterProjects(projects, 'no match'), isEmpty);
    expect(filterProjects(projects, '  '), projects);
  });

  testWidgets('each project says what it contains', (tester) async {
    final repo = _FakeRepo([
      const Project(id: 'a', name: 'Billing'),
      const Project(id: 'b', name: 'Empty one')
    ])
      ..definitions = const [
        DefinitionSummary(
            kind: DefinitionKind.agent,
            id: 'x',
            name: 'x',
            hasDraft: false,
            latestVersion: 1,
            projectId: 'a'),
        DefinitionSummary(
            kind: DefinitionKind.process,
            id: 'y',
            name: 'y',
            hasDraft: false,
            latestVersion: 1,
            projectId: 'a'),
      ];
    await _pump(tester, repo);
    expect(
        find.descendant(
            of: find.byKey(const ValueKey('contains-a')),
            matching: find.text('1 agent · 1 process')),
        findsOneWidget);
    expect(
        find.descendant(
            of: find.byKey(const ValueKey('contains-b')),
            matching: find.text('Empty')),
        findsOneWidget);
  });

  testWidgets(
      'opening a project selects it and goes to the section for what it holds',
      (tester) async {
    final repo = _FakeRepo([const Project(id: 'a', name: 'Billing')])
      ..definitions = const [
        DefinitionSummary(
            kind: DefinitionKind.agent,
            id: 'x',
            name: 'x',
            hasDraft: false,
            latestVersion: 1,
            projectId: 'a'),
      ];
    await _pump(tester, repo);
    final c =
        ProviderScope.containerOf(tester.element(find.byType(ProjectsScreen)));
    await tester.tap(find.byTooltip('Open project'));
    await tester.pump();
    expect(c.read(activeProjectIdProvider), 'a');
    expect(c.read(selectedNavKeyProvider), 'agents');
    expect(c.read(studioModeProvider), isNull,
        reason: 'the mode is untouched when it already shows the section');
  });

  testWidgets(
      'deleting a project clears it if it becomes active while deletion is pending',
      (tester) async {
    tester.view.physicalSize = const Size(1280, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final repo = _DelayedDeleteRepo([
      const Project(id: 'alpha', name: 'Alpha'),
      const Project(id: 'beta', name: 'Beta'),
    ]);
    await _pump(tester, repo);
    final container =
        ProviderScope.containerOf(tester.element(find.byType(ProjectsScreen)));
    container.read(activeProjectIdProvider.notifier).state = 'beta';
    container.read(activeBpmnDiagramIdProvider.notifier).state = 'beta-process';
    await tester.pump();

    await tester.tap(find.byTooltip('Delete project').first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Delete').last);
    await tester.pump();

    // Simulate a separate scope change while the repository request is pending.
    container.read(activeProjectIdProvider.notifier).state = 'alpha';
    container.read(activeBpmnDiagramIdProvider.notifier).state =
        'alpha-process';
    repo.deleteCompleter.complete();
    await tester.pumpAndSettle();

    expect(container.read(activeProjectIdProvider), isNull);
    expect(container.read(activeBpmnDiagramIdProvider), isNull);
    expect(repo.projects.map((project) => project.id), ['beta']);
  });

  testWidgets('"From a template" opens the workspace gallery', (tester) async {
    await _pump(tester, _FakeRepo([const Project(id: 'a', name: 'Billing')]));
    final c =
        ProviderScope.containerOf(tester.element(find.byType(ProjectsScreen)));
    await tester.tap(find.text('From a template'));
    await tester.pump();
    expect(c.read(selectedNavKeyProvider), 'workspace');
  });
}
