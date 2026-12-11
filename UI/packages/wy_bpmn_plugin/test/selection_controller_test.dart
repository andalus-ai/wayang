import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';
import 'package:wy_bpmn_plugin/selection.dart';

import 'support/fake_bpmn_repository.dart';

BpmnController controller() => BpmnController(FakeBpmnRepository(), '');

void main() {
  test('toggle builds a group; primary node exists only for one selection', () {
    final c = controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    final b = c.addNode(BpmnElementType.userTask, 300, 10);
    expect(c.state.selectedNodeIds, {b});
    expect(c.state.selectedNodeId, b);
    c.toggleNode(a);
    expect(c.state.selectedNodeIds, {a, b});
    expect(c.state.selectedNodeId, isNull);
    c.toggleNode(b);
    expect(c.state.selectedNodeIds, {a});
    expect(c.state.selectedNodeId, a);
    c.toggleNode(a);
    expect(c.state.selectedNodeIds, isEmpty);
    expect(c.state.selectedNodeId, isNull);
  });

  test('select all, unknown ids are ignored, clear empties selection', () {
    final c = controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    final b = c.addNode(BpmnElementType.endEvent, 300, 10);
    c.selectAllNodes();
    expect(c.state.selectedNodeIds, {a, b});
    c.selectNodes(['nope', a]);
    expect(c.state.selectedNodeIds, {a});
    c.clearSelection();
    expect(c.state.selectedNodeIds, isEmpty);
  });

  test('group drag moves every member and is one undo step', () {
    final c = controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    final b = c.addNode(BpmnElementType.userTask, 300, 10);
    c.selectAllNodes();
    final before = c.state.diagram;
    final starts = {
      for (final id in [a, b])
        id: Offset(before.node(id)!.x, before.node(id)!.y)
    };
    c.dragGroup(starts, 50, 20);
    c.dragGroup(starts, 60, 25);
    c.endDragGroup(before);
    expect(c.state.diagram.node(a)!.x, 70);
    expect(c.state.diagram.node(b)!.y, 35);
    c.undo();
    expect(c.state.diagram.node(a)!.x, 10);
    expect(c.state.diagram.node(b)!.x, 300);
  });

  test('removing a group deletes all its nodes in one undo step', () {
    final c = controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    final b = c.addNode(BpmnElementType.userTask, 300, 10);
    c.addNode(BpmnElementType.endEvent, 600, 10);
    c.selectNodes([a, b]);
    c.removeSelected();
    expect(c.state.diagram.nodeCount, 1);
    expect(c.state.selectedNodeIds, isEmpty);
    c.undo();
    expect(c.state.diagram.nodeCount, 3);
  });

  test('duplicate copies only internal flows and selects the copies', () {
    final c = controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    final b = c.addNode(BpmnElementType.userTask, 300, 10);
    final outside = c.addNode(BpmnElementType.endEvent, 600, 10);
    c.startConnection(a, Offset.zero);
    c.completeConnection(b);
    c.startConnection(b, Offset.zero);
    c.completeConnection(outside);
    c.selectNodes([a, b]);
    c.duplicateSelected();
    expect(c.state.diagram.nodeCount, 5);
    expect(c.state.diagram.flowList.length, 3,
        reason: 'a->b is copied; b->outside is not');
    expect(c.state.selectedNodeIds.length, 2);
    expect(c.state.selectedNodeIds.intersection({a, b, outside}), isEmpty);
    final copy = c.state.diagram.node(c.state.selectedNodeIds.first)!;
    expect(copy.x == 50 || copy.x == 340, isTrue);
    c.undo();
    expect(c.state.diagram.nodeCount, 3);
  });

  test('align requires multiple nodes and records one undo step', () {
    final c = controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 80);
    final b = c.addNode(BpmnElementType.userTask, 300, 20);
    c.selectNodes([a]);
    c.alignSelected(horizontal: true);
    expect(c.state.canUndo, isTrue);
    c.selectNodes([a, b]);
    c.alignSelected(horizontal: false);
    expect(c.state.diagram.node(a)!.y, 20);
    expect(c.state.diagram.node(b)!.y, 20);
    c.alignSelected(horizontal: true);
    expect(c.state.diagram.node(b)!.x, 10);
    c.undo();
    expect(c.state.diagram.node(b)!.x, 300);
    expect(c.state.diagram.node(a)!.y, 20);
  });

  test('group drag assigns lane membership and undoes it with the move', () {
    final c = controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    final b = c.addNode(BpmnElementType.userTask, 300, 10);
    c.selectAllNodes();
    final before = c.state.diagram.copyWith(lanes: const [
      BpmnLane(id: 'l1', name: 'A', order: 0, height: 200),
      BpmnLane(id: 'l2', name: 'B', order: 1, height: 200),
    ]);
    c.dragGroup({a: const Offset(10, 10), b: const Offset(300, 10)}, 0, 220);
    c.endDragGroup(before, lanes: {a: 'l2', b: 'l2'});
    expect(c.state.diagram.node(a)!.laneId, 'l2');
    expect(c.state.diagram.node(b)!.y, 230);
    c.undo();
    expect(c.state.diagram.node(a)!.y, 10);
    expect(c.state.diagram.node(a)!.laneId, isNot('l2'));
  });
}
