import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/design_system/wds.dart';
import 'package:wayang_studio/features/bpmn/bpmn_screen.dart';
import 'package:wayang_studio/providers/bpmn_provider.dart';

void main() {
  testWidgets('BPMN empty process catalog uses the shared WDS empty state',
      (tester) async {
    // This test targets the empty-state composition, not the BPMN editor toolbar.
    tester.view.physicalSize = const Size(1280, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://127.0.0.1:1')),
    );

    await tester.pumpWidget(ProviderScope(
      overrides: [
        bpmnDiagramListProvider.overrideWith((ref) async => const []),
        bpmnControllerProvider
            .overrideWith((ref) => BpmnController(repository, '')),
      ],
      child: const MaterialApp(home: Scaffold(body: BpmnScreen())),
    ));
    await tester.pumpAndSettle();

    expect(find.byType(WdsEmptyState), findsOneWidget);
    expect(find.text('No process yet'), findsOneWidget);
    expect(
        find.text(
            'Create a process or import BPMN 2.0 XML to start designing.'),
        findsOneWidget);
  });
}
