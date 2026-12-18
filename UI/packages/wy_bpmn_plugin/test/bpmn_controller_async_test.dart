import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';

class _ControlledRepository implements BpmnRepositoryPort {
  final loadCompleter = Completer<BpmnDiagram>();
  final saveCompleter = Completer<BpmnDiagram>();
  final validationCompleters = <Completer<List<BpmnDiagnostic>>>[];
  BpmnDiagram? savedSnapshot;

  @override
  Future<BpmnDiagram> loadDiagram(String id) => loadCompleter.future;

  @override
  Future<BpmnDiagram> saveDiagram(BpmnDiagram diagram) {
    savedSnapshot = diagram;
    return saveCompleter.future;
  }

  @override
  Future<List<BpmnDiagnostic>> validateDiagram(BpmnDiagram diagram) {
    final completer = Completer<List<BpmnDiagnostic>>();
    validationCompleters.add(completer);
    return completer.future;
  }

  @override
  Future<int> publishDiagram(String id) async => 1;

  @override
  Future<String> exportBpmn(String id) async => '';
}

void main() {
  group('BpmnController asynchronous lifecycle', () {
    test('ignores validation for a diagram edited while validation is pending', () async {
      final repository = _ControlledRepository();
      final controller = BpmnController(repository, '');

      final validation = controller.validate();
      controller.addNote(10, 20);
      repository.validationCompleters.single.complete([
        const BpmnDiagnostic(
          severity: DiagnosticLevel.error,
          message: 'Stale validation result',
        ),
      ]);
      await validation;

      expect(controller.state.diagnostics, isEmpty);
      expect(controller.state.validating, isFalse);
      expect(controller.state.dirty, isTrue);
      controller.dispose();
    });

    test('keeps newer edits dirty when an older snapshot finishes saving', () async {
      final repository = _ControlledRepository();
      final controller = BpmnController(repository, '');

      final noteId = controller.addNote(10, 20);
      final save = controller.save();
      final savedSnapshot = repository.savedSnapshot!;
      controller.updateNoteText(noteId, 'edited while save is pending');
      repository.saveCompleter.complete(savedSnapshot.copyWith(revision: 7));
      expect(await save, isTrue);

      expect(controller.state.diagram.notes[noteId]?.text, 'edited while save is pending');
      expect(controller.state.diagram.revision, 7);
      expect(controller.state.dirty, isTrue);
      expect(controller.state.saving, isFalse);
      controller.dispose();
    });

    test('does not update a disposed controller after a pending load completes', () async {
      final repository = _ControlledRepository();
      final controller = BpmnController(repository, 'process-a');

      controller.dispose();
      repository.loadCompleter.complete(const BpmnDiagram(id: 'process-a'));
      await Future<void>.delayed(Duration.zero);
    });
  });
}
