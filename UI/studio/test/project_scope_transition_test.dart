import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wayang_studio/features/projects/project_scope_transition.dart';
import 'package:wayang_studio/features/projects/provider/project_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_core/core/unsaved_edits.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_controller.dart';
import 'package:wy_dmn_plugin/dmn_repository.dart';
import 'package:wy_dmn_plugin/provider/dmn_provider.dart';
import 'package:wy_schema/wy_schema.dart';

class _TestDmnRepository implements DmnRepositoryPort {
  _TestDmnRepository({this.failSave = false});

  final bool failSave;

  @override
  Future<DmnDecisionTable> loadTable(String id) async =>
      const DmnDecisionTable(id: 'decision-a', name: 'Risk');

  @override
  Future<DmnDecisionTable> saveTable(DmnDecisionTable table) async {
    if (failSave) throw const DmnRepositoryException('save failed');
    return table;
  }

  @override
  Future<ValidationReport> validateTable(DmnDecisionTable table) async =>
      const ValidationReport(valid: true, items: []);

  @override
  Future<int> publishTable(String id) async => 1;
}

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

  testWidgets(
    'dirty DMN draft prompts on project switch and failed save keeps old scope',
    (tester) async {
      final controller = DmnController(
        _TestDmnRepository(failSave: true),
        '',
      )..seed(const DmnDecisionTable(
          id: 'decision-a',
          name: 'Risk',
        ));
      controller.renameTable('Risk (edited)');
      final container = ProviderContainer(
        overrides: [
          dmnControllerProvider('decision-a').overrideWith((ref) => controller),
        ],
      );
      addTearDown(container.dispose);
      final dmnSub =
          container.listen(dmnControllerProvider('decision-a'), (_, __) {});
      addTearDown(dmnSub.close);
      container.read(activeProjectIdProvider.notifier).state = 'project-a';
      container.read(activeDecisionTableIdProvider.notifier).state =
          'decision-a';
      container.read(unsavedEditorsProvider.notifier).state = {'dmn:decision-a'};

      final result = Completer<bool>();
      await tester.pumpWidget(
        UncontrolledProviderScope(
          container: container,
          child: MaterialApp(
            home: Consumer(
              builder: (context, ref, _) => Scaffold(
                body: TextButton(
                  onPressed: () async {
                    result.complete(
                      await changeWorkspaceProjectScope(
                        context,
                        ref,
                        'project-b',
                      ),
                    );
                  },
                  child: const Text('Switch project'),
                ),
              ),
            ),
          ),
        ),
      );

      await tester.tap(find.text('Switch project'));
      await tester.pumpAndSettle();

      expect(
        find.text(
          'Save your changes to decision table "Risk (edited)" before leaving?',
        ),
        findsOneWidget,
      );

      await tester.tap(find.text('Save changes'));
      await tester.pumpAndSettle();

      expect(await result.future, isFalse);
      expect(container.read(activeProjectIdProvider), 'project-a');
      expect(container.read(activeDecisionTableIdProvider), 'decision-a');
      expect(controller.state.dirty, isTrue);
    },
  );

  testWidgets('applying a project scope clears BPMN and DMN selections',
      (tester) async {
    final container = ProviderContainer();
    addTearDown(container.dispose);
    container.read(activeProjectIdProvider.notifier).state = 'project-a';
    container.read(activeBpmnDiagramIdProvider.notifier).state = 'process-a';
    container.read(activeDecisionTableIdProvider.notifier).state = 'decision-a';

    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp(
          home: Consumer(
            builder: (context, ref, _) => Scaffold(
              body: TextButton(
                onPressed: () => applyWorkspaceProjectScope(ref, 'project-b'),
                child: const Text('Switch project'),
              ),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Switch project'));
    await tester.pump();

    expect(container.read(activeProjectIdProvider), 'project-b');
    expect(container.read(activeBpmnDiagramIdProvider), isNull);
    expect(container.read(activeDecisionTableIdProvider), isNull);
  });
}
