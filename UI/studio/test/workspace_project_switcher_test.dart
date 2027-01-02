import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wayang_studio/features/projects/provider/project_provider.dart';
import 'package:wayang_studio/features/shell/workspace_project_switcher.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';

class _Repository extends WayangRepository {
  _Repository()
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));

  @override
  Future<List<Project>> listProjects() async => const [
        Project(id: 'alpha', name: 'Alpha workspace'),
        Project(id: 'beta', name: 'Beta workspace'),
      ];
}

void main() {
  testWidgets('switcher displays the active project and changes scope',
      (tester) async {
    final container = ProviderContainer(overrides: [
      repositoryProvider.overrideWithValue(_Repository()),
    ]);
    addTearDown(container.dispose);
    container.read(activeBpmnDiagramIdProvider.notifier).state =
        'alpha-process';
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: const MaterialApp(
          home: Scaffold(body: WorkspaceProjectSwitcher()),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('All projects'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('workspace-project-switcher')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Alpha workspace').last);
    await tester.pumpAndSettle();
    expect(container.read(activeProjectIdProvider), 'alpha');
    expect(container.read(activeBpmnDiagramIdProvider), isNull);
    expect(find.text('Alpha workspace'), findsOneWidget);
  });

  testWidgets('compact switcher keeps project scope available as an icon',
      (tester) async {
    final container = ProviderContainer(overrides: [
      repositoryProvider.overrideWithValue(_Repository()),
    ]);
    addTearDown(container.dispose);
    final semantics = tester.ensureSemantics();
    try {

    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: const MaterialApp(
          home: Scaffold(body: WorkspaceProjectSwitcher(compact: true)),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.byIcon(Icons.folder_open_outlined), findsOneWidget);
    expect(
        find.bySemanticsLabel('Project scope: All projects'), findsOneWidget);
    expect(find.text('All projects'), findsNothing);

    await tester.tap(find.byKey(const ValueKey('workspace-project-switcher')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Beta workspace').last);
    await tester.pumpAndSettle();

    expect(container.read(activeProjectIdProvider), 'beta');
    expect(
        find.bySemanticsLabel('Project scope: Beta workspace'), findsOneWidget);
    } finally {
      semantics.dispose();
    }
  });

  testWidgets('manage projects navigates to the projects section',
      (tester) async {
    final container = ProviderContainer(overrides: [
      repositoryProvider.overrideWithValue(_Repository()),
    ]);
    addTearDown(container.dispose);
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: const MaterialApp(
          home: Scaffold(body: WorkspaceProjectSwitcher()),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('workspace-project-switcher')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Manage projects'));
    await tester.pumpAndSettle();
    expect(container.read(selectedNavKeyProvider), 'projects');
  });

  testWidgets('switcher exposes a loading state while projects are fetched',
      (tester) async {
    final pending = Completer<List<Project>>();
    final container = ProviderContainer(overrides: [
      projectsProvider.overrideWith((ref) => pending.future),
    ]);
    addTearDown(container.dispose);

    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: const MaterialApp(
          home: Scaffold(body: WorkspaceProjectSwitcher()),
        ),
      ),
    );

    expect(find.text('Loading projects…'), findsOneWidget);
    expect(
        find.byKey(const ValueKey('workspace-project-switcher')), findsNothing);

    pending.complete(const []);
    await tester.pumpAndSettle();
    expect(find.text('All projects'), findsOneWidget);
  });

  testWidgets('switcher exposes a retry action when project loading fails',
      (tester) async {
    var attempts = 0;
    final container = ProviderContainer(overrides: [
      projectsProvider.overrideWith((ref) async {
        attempts++;
        if (attempts == 1) throw StateError('temporary failure');
        return const <Project>[];
      }),
    ]);
    addTearDown(container.dispose);

    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: const MaterialApp(
          home: Scaffold(body: WorkspaceProjectSwitcher()),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Projects unavailable'), findsOneWidget);
    expect(find.byType(OutlinedButton), findsOneWidget);

    await tester.tap(find.byType(OutlinedButton));
    await tester.pumpAndSettle();

    expect(attempts, 2);
    expect(find.text('All projects'), findsOneWidget);
  });
}
