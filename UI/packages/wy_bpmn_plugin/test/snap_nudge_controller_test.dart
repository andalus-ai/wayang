import 'dart:async';
import 'dart:ui' show Offset;

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';
import 'package:wy_bpmn_plugin/selection.dart';

import 'support/fake_bpmn_repository.dart';

void main() {
  test('snapToGrid rounds to nearest cell and leaves values alone without a grid', () {
    expect(snapToGrid(29, 20), 20);
    expect(snapToGrid(31, 20), 40);
    expect(snapToGrid(-9, 20), 0);
    expect(snapToGrid(-11, 20), -20);
    expect(snapToGrid(33.3, 0), 33.3);
  });

  test('arrow-key step is a grid cell or one pixel with shift', () {
    expect(nudgeStep(fine: false), 20);
    expect(nudgeStep(fine: true), 1);
    expect(nudgeStep(fine: false, grid: 10), 10);
  });

  test('nudging moves selection in one undo step per press', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final a = c.addNode(BpmnElementType.userTask, 100, 100);
    final b = c.addNode(BpmnElementType.userTask, 300, 100);
    c.clearSelection();
    c.nudgeSelected(20, 0);
    expect(c.state.diagram.node(a)!.x, 100);
    c.selectNodes([a, b]);
    c.nudgeSelected(20, -1);
    c.nudgeSelected(20, -1);
    expect(c.state.diagram.node(a)!.x, 140);
    expect(c.state.diagram.node(b)!.y, 98);
    c.undo();
    expect(c.state.diagram.node(a)!.x, 120);
    c.undo();
    expect(c.state.diagram.node(a)!.x, 100);
    c.dispose();
  });
  test('single-node drag records the pre-drag position as one undo step', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final id = c.addNode(BpmnElementType.userTask, 100, 100);

    c.beginNodeDrag();
    c.dragNode(id, 180, 140);
    c.endDragNode(id, clearLane: true);

    expect((c.state.diagram.node(id)!.x, c.state.diagram.node(id)!.y), (180, 140));
    c.undo();
    expect((c.state.diagram.node(id)!.x, c.state.diagram.node(id)!.y), (100, 100));
    c.dispose();
  });

  test('a click without node movement does not add an undo checkpoint', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final id = c.addNode(BpmnElementType.userTask, 100, 100);

    c.beginNodeDrag();
    c.endDragNode(id, clearLane: true);
    c.undo();

    expect(c.state.diagram.node(id), isNull);
    c.dispose();
  });

  test('a group drag without movement does not add an undo checkpoint', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final a = c.addNode(BpmnElementType.userTask, 100, 100);
    final b = c.addNode(BpmnElementType.userTask, 300, 100);
    final before = c.state.diagram;
    final starts = {
      a: const Offset(100, 100),
      b: const Offset(300, 100),
    };

    c.dragGroup(starts, 0, 0);
    c.endDragGroup(before);
    c.undo();

    expect(c.state.diagram.node(a), isNotNull);
    expect(c.state.diagram.node(b), isNull);
    c.dispose();
  });

  test('a changed group drag is recorded as one undo step', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final a = c.addNode(BpmnElementType.userTask, 100, 100);
    final b = c.addNode(BpmnElementType.userTask, 300, 100);
    final before = c.state.diagram;
    final starts = {
      a: const Offset(100, 100),
      b: const Offset(300, 100),
    };

    c.dragGroup(starts, 40, 20);
    c.endDragGroup(before);

    expect(c.state.diagram.node(a)!.x, 140);
    expect(c.state.diagram.node(b)!.x, 340);
    c.undo();
    expect(c.state.diagram.node(a)!.x, 100);
    expect(c.state.diagram.node(b)!.x, 300);
    c.dispose();
  });

  test('a note click without movement does not add an undo checkpoint', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final id = c.addNote(100, 100);

    c.beginNoteDrag();
    c.endNoteDrag(id);
    c.undo();

    expect(c.state.diagram.notes, isEmpty);
    c.dispose();
  });

  test('a changed note drag is recorded as one undo step', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final id = c.addNote(100, 100);

    c.beginNoteDrag();
    c.dragNote(id, 150, 130);
    c.endNoteDrag(id);

    expect(c.state.diagram.notes[id]!.x, 150);
    expect(c.state.diagram.notes[id]!.y, 130);
    c.undo();
    expect(c.state.diagram.notes[id]!.x, 100);
    expect(c.state.diagram.notes[id]!.y, 100);
    c.dispose();
  });

  test('lifecycle save replaces stale validation and preserves undo history', () async {
    final repository = _PendingValidationRepository();
    final c = BpmnController(repository, '');
    final nodeId = c.addNode(BpmnElementType.userTask, 100, 100);
    expect(c.state.canUndo, isTrue);
    expect(repository.validations, hasLength(1));

    // addNode started validation for the pre-rename snapshot.
    final renamed = c.state.diagram.copyWith(name: 'Renamed process');
    c.acceptSavedDiagram(renamed);

    expect(c.state.diagram.name, 'Renamed process');
    expect(c.state.dirty, isFalse);
    expect(c.state.canUndo, isTrue);
    expect(repository.validations, hasLength(2));

    repository.validations.first.complete(const []);
    await Future<void>.delayed(Duration.zero);
    expect(c.state.validating, isTrue);

    repository.validations.last.complete(const []);
    await Future<void>.delayed(Duration.zero);
    expect(c.state.validating, isFalse);

    c.undo();
    expect(c.state.diagram.node(nodeId), isNull);
    c.dispose();
  });
}

class _PendingValidationRepository extends FakeBpmnRepository {
  final validations = <Completer<List<BpmnDiagnostic>>>[];

  @override
  Future<List<BpmnDiagnostic>> validateDiagram(BpmnDiagram diagram) {
    final completer = Completer<List<BpmnDiagnostic>>();
    validations.add(completer);
    return completer.future;
  }
}
