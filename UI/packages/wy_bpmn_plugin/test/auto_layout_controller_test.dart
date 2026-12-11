import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/auto_layout.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';

import 'support/fake_bpmn_repository.dart';

BpmnDiagram _chain() {
  var d = BpmnDiagram.empty;
  for (final id in ['s', 'a', 'b', 'e']) {
    d = d.addNode(BpmnNode(
      id: id, type: BpmnElementType.userTask,
      x: 900 - d.nodeCount * 10.0, y: 500,
    ));
  }
  d = d.connect(const BpmnFlow(id: 'f1', from: 's', to: 'a'));
  d = d.connect(const BpmnFlow(id: 'f2', from: 'a', to: 'b'));
  return d.connect(const BpmnFlow(id: 'f3', from: 'b', to: 'e'));
}

void main() {
  test('a chain lays out left to right, one column each', () {
    final p = layeredLayout(_chain());
    expect(p['s'], const Offset(layoutMargin, layoutMargin));
    expect(p['a']!.dx, layoutMargin + layoutColumn);
    expect(p['e']!.dx, layoutMargin + 3 * layoutColumn);
    expect(p['e']!.dy, layoutMargin);
  });

  test('a split stacks the branches in one column', () {
    final d = _chain().addNode(const BpmnNode(id: 'c', type: BpmnElementType.userTask, x: 0, y: 0))
      .connect(const BpmnFlow(id: 'f4', from: 'a', to: 'c'));
    final p = layeredLayout(d);
    expect(p['b']!.dx, p['c']!.dx);
    expect(p['b']!.dy == p['c']!.dy, isFalse);
  });

  test('a cycle terminates', () {
    final p = layeredLayout(_chain().connect(const BpmnFlow(id: 'back', from: 'e', to: 's')));
    expect(p.length, 4);
  });

  test('a subset keeps its top-left corner and ignores other nodes', () {
    final d = _chain();
    final p = layeredLayout(d, only: {'a', 'b'});
    expect(p.keys.toSet(), {'a', 'b'});
    expect(p['a']!.dy, 500);
  });

  test('with lanes a node stays in its own band', () {
    var d = BpmnDiagram.empty.copyWith(lanes: const [
      BpmnLane(id: 'l1', name: 'A', order: 0, height: 200),
      BpmnLane(id: 'l2', name: 'B', order: 1, height: 200),
    ]);
    d = d.addNode(const BpmnNode(id: 'x', type: BpmnElementType.userTask, x: 0, y: 0, laneId: 'l1'));
    d = d.addNode(const BpmnNode(id: 'y', type: BpmnElementType.userTask, x: 0, y: 0, laneId: 'l2'));
    final p = layeredLayout(d);
    expect(p['x']!.dy, 40);
    expect(p['y']!.dy, 240);
  });

  test('controller auto-layout is one undoable step', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final a = c.addNode(BpmnElementType.userTask, 400, 300);
    final b = c.addNode(BpmnElementType.userTask, 100, 50);
    c.startConnection(a, Offset.zero);
    c.completeConnection(b);
    c.clearSelection();
    c.autoLayout();
    expect(c.state.diagram.node(b)!.x - c.state.diagram.node(a)!.x, layoutColumn);
    c.undo();
    expect(c.state.diagram.node(a)!.x, 400);
    expect(c.state.diagram.node(b)!.x, 100);
    c.dispose();
  });
}
