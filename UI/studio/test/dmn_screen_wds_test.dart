import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/features/dmn/dmn_screen.dart';
import 'package:wayang_studio/models/wayang.dart';
import 'package:wayang_studio/providers/app_providers.dart';
import 'package:wayang_studio/design_system/wds.dart';

class _EmptyDecisionRepo extends WayangRepository {
  _EmptyDecisionRepo()
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));

  @override
  Future<List<DefinitionSummary>> listDefinitions(DefinitionKind kind,
          {String? projectId}) async =>
      const [];
}

void main() {
  testWidgets('DMN catalog uses WDS page and empty-state composition',
      (tester) async {
    final repo = _EmptyDecisionRepo();
    await tester.pumpWidget(ProviderScope(
      overrides: [repositoryProvider.overrideWithValue(repo)],
      child: const MaterialApp(home: Scaffold(body: DmnScreen())),
    ));
    await tester.pumpAndSettle();

    expect(find.byType(WdsPageHeader), findsOneWidget);
    expect(find.byType(WdsEmptyState), findsOneWidget);
    expect(find.text('DMN Decision Tables'), findsOneWidget);
    expect(find.text('No decision tables yet'), findsOneWidget);
  });
}
