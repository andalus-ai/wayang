import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/screens/dmn_edit_confirmation.dart';

void main() {
  Future<Future<bool>> showConfirmation(
    WidgetTester tester, {
    required Future<bool> Function() save,
  }) async {
    late Future<bool> result;
    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () {
                result = confirmDmnEditorDiscardEdits(
                  context,
                  what: 'decision table "Risk"',
                  save: save,
                );
              },
              child: const Text('Switch table'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Switch table'));
    await tester.pumpAndSettle();
    expect(find.text('Unsaved changes'), findsOneWidget);
    return result;
  }

  testWidgets('failed save prevents switching away from the dirty table', (
    tester,
  ) async {
    var saveCalls = 0;
    final result = await showConfirmation(
      tester,
      save: () async {
        saveCalls++;
        return false;
      },
    );

    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();

    expect(await result, isFalse);
    expect(saveCalls, 1);
  });

  testWidgets('successful save permits switching to another table', (
    tester,
  ) async {
    var saveCalls = 0;
    final result = await showConfirmation(
      tester,
      save: () async {
        saveCalls++;
        return true;
      },
    );

    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();

    expect(await result, isTrue);
    expect(saveCalls, 1);
  });

  testWidgets('discard permits switching without saving', (tester) async {
    var saveCalls = 0;
    final result = await showConfirmation(
      tester,
      save: () async {
        saveCalls++;
        return true;
      },
    );

    await tester.tap(find.text('Discard'));
    await tester.pumpAndSettle();

    expect(await result, isTrue);
    expect(saveCalls, 0);
  });

  testWidgets('cancel keeps the current table selected', (tester) async {
    var saveCalls = 0;
    final result = await showConfirmation(
      tester,
      save: () async {
        saveCalls++;
        return true;
      },
    );

    await tester.tap(find.text('Cancel'));
    await tester.pumpAndSettle();

    expect(await result, isFalse);
    expect(saveCalls, 0);
  });
}
