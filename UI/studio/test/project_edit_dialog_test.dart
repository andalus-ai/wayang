import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wayang_studio/features/projects/project_edit_dialog.dart';

void main() {
  testWidgets('project dialog validates names before saving', (tester) async {
    var saveCalls = 0;
    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () => showDialog<bool>(
                context: context,
                builder: (_) => ProjectEditDialog(
                  id: null,
                  current: null,
                  others: const ['Billing'],
                  onSave: (_) async {
                    saveCalls++;
                  },
                ),
              ),
              child: const Text('Open'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Open'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), ' billing ');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();

    expect(find.text('Another project already has this name.'), findsOneWidget);
    expect(saveCalls, 0);
  });

  testWidgets('project dialog delegates persistence and closes on success',
      (tester) async {
    String? savedName;
    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () => showDialog<bool>(
                context: context,
                builder: (_) => ProjectEditDialog(
                  id: null,
                  current: null,
                  others: const [],
                  onSave: (name) async {
                    savedName = name;
                  },
                ),
              ),
              child: const Text('Open'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Open'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), '  Billing  ');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();

    expect(savedName, 'Billing');
    expect(find.text('New project'), findsNothing);
  });
}
