import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wayang_studio/providers/repository_provider.dart';
import 'package:wayang_studio/providers/navigation_provider.dart';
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
    container.read(activeBpmnDiagramIdProvider.notifier).state = 'alpha-process';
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
}
