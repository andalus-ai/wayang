import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wds/components/icon_button.dart';
import 'package:wds/components/page_header.dart';
import 'package:wds/components/wds_button.dart';
import 'package:wds/components/wds_surface.dart';
import 'package:wds/inspector.dart';
import 'package:wayang_studio/features/release/screens/config_screen.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wayang_studio/features/release/models/config_item.dart';
import 'package:wayang_studio/features/release/provider/config_provider.dart';
import 'package:wayang_studio/features/projects/provider/project_provider.dart';

void main() {
  testWidgets(
      'configuration uses WDS while preserving visible non-secret values',
      (tester) async {
    await tester.pumpWidget(ProviderScope(
      overrides: [
        configProvider.overrideWith((ref) async => [
              const ConfigItem(
                key: 'BASE_URL',
                value: 'https://api.example.test',
                version: 1,
                project: 'p1',
              ),
            ]),
        projectsProvider.overrideWith((ref) async => [
              const Project(id: 'p1', name: 'Billing'),
            ]),
      ],
      child: const MaterialApp(
        home: Scaffold(body: ConfigScreen()),
      ),
    ));
    await tester.pumpAndSettle();

    expect(find.byType(WdsPageHeader), findsOneWidget);
    expect(find.byType(WdsButton), findsOneWidget);
    expect(find.byType(WdsSurface), findsOneWidget);
    expect(find.byType(WdsIconButton), findsOneWidget);
    expect(find.text('BASE_URL'), findsOneWidget);
    expect(find.text('https://api.example.test'), findsOneWidget);

    await tester.tap(find.text('BASE_URL'));
    await tester.pumpAndSettle();
    expect(find.text('Edit BASE_URL'), findsOneWidget);
    expect(find.byType(WdsFieldGroup), findsOneWidget);
    await tester.tap(find.text('Cancel'));
    await tester.pumpAndSettle();
  });
}
