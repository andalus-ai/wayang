import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_provider.dart';
import 'package:wayang_studio/features/projects/provider/project_provider.dart';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/projects/project_scope_transition.dart';

void main() {
  Future<Completer<bool>> showConfirmation(
    WidgetTester tester, {
    required Future<bool> Function() save,
  }) async {
    final result = Completer<bool>();
    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () async {
                result.complete(
                  await confirmBpmnDiscardEdits(
                    context,
                    what: 'process "Billing"',
                    save: save,
                  ),
                );
              },
              child: const Text('Change project'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Change project'));
    await tester.pumpAndSettle();
    expect(find.text('Unsaved changes'), findsOneWidget);
    expect(find.text('Save your changes to process "Billing" before leaving?'),
        findsOneWidget);
    return result;
  }

  testWidgets('discard confirms the transition without saving', (tester) async {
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

    expect(await result.future, isTrue);
    expect(saveCalls, 0);
  });

  testWidgets('stay here cancels the transition without saving',
      (tester) async {
    var saveCalls = 0;
    final result = await showConfirmation(
      tester,
      save: () async {
        saveCalls++;
        return true;
      },
    );

    await tester.tap(find.text('Stay here'));
    await tester.pumpAndSettle();

    expect(await result.future, isFalse);
    expect(saveCalls, 0);
  });

  testWidgets('save confirms only after persistence succeeds', (tester) async {
    var saveCalls = 0;
    final result = await showConfirmation(
      tester,
      save: () async {
        saveCalls++;
        return true;
      },
    );

    await tester.tap(find.text('Save changes'));
    await tester.pumpAndSettle();

    expect(await result.future, isTrue);
    expect(saveCalls, 1);
  });

  testWidgets('failed save cancels the transition', (tester) async {
    var saveCalls = 0;
    final result = await showConfirmation(
      tester,
      save: () async {
        saveCalls++;
        return false;
      },
    );

    await tester.tap(find.text('Save changes'));
    await tester.pumpAndSettle();

    expect(await result.future, isFalse);
    expect(saveCalls, 1);
  });
}
