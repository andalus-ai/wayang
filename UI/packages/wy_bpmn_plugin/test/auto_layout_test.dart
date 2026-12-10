import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/auto_layout.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';

BpmnDiagram _chain() {
  var diagram = BpmnDiagram.empty;
  for (final id in ['s', 'a', 'b', 'e']) {
    diagram = diagram.addNode(BpmnNode(
      id: id,
      type: BpmnElementType.userTask,
      x: 900 - diagram.nodeCount * 10.0,
      y: 500,
    ));
  }
  diagram = diagram.connect(const BpmnFlow(id: 'f1', from: 's', to: 'a'));
  diagram = diagram.connect(const BpmnFlow(id: 'f2', from: 'a', to: 'b'));
  diagram = diagram.connect(const BpmnFlow(id: 'f3', from: 'b', to: 'e'));
  return diagram;
}

void main() {
  test('a chain lays out left to right, one column each', () {
    final positions = layeredLayout(_chain());
    expect(positions['s'], const Offset(layoutMargin, layoutMargin));
    expect(positions['a']!.dx, layoutMargin + layoutColumn);
    expect(positions['e']!.dx, layoutMargin + 3 * layoutColumn);
    expect(positions['e']!.dy, layoutMargin);
  });

  test('a split stacks the branches in one column', () {
    var diagram = _chain().addNode(const BpmnNode(
      id: 'c', type: BpmnElementType.userTask, x: 0, y: 0,
    ));
    diagram = diagram.connect(const BpmnFlow(id: 'f4', from: 'a', to: 'c'));
    final positions = layeredLayout(diagram);
    expect(positions['b']!.dx, positions['c']!.dx);
    expect(positions['b']!.dy == positions['c']!.dy, isFalse);
  });

  test('a cycle terminates', () {
    final diagram = _chain().connect(
      const BpmnFlow(id: 'back', from: 'e', to: 's'),
    );
    expect(layeredLayout(diagram).length, 4);
  });

  test('a subset keeps its top-left corner and ignores other nodes', () {
    final diagram = _chain();
    final positions = layeredLayout(diagram, only: {'a', 'b'});
    expect(positions.keys.toSet(), {'a', 'b'});
    final a = diagram.node('a')!, b = diagram.node('b')!;
    final minX = a.x < b.x ? a.x : b.x;
    expect(positions['a']!.dx, minX);
    expect(positions['b']!.dx, minX + layoutColumn);
    expect(positions['a']!.dy, 500);
  });

  test('with lanes a node stays in its own band', () {
    var diagram = BpmnDiagram.empty.copyWith(lanes: const [
      BpmnLane(id: 'l1', name: 'A', order: 0, height: 200),
      BpmnLane(id: 'l2', name: 'B', order: 1, height: 200),
    ]);
    diagram = diagram.addNode(const BpmnNode(
      id: 'x', type: BpmnElementType.userTask, x: 0, y: 0, laneId: 'l1',
    ));
    diagram = diagram.addNode(const BpmnNode(
      id: 'y', type: BpmnElementType.userTask, x: 0, y: 0, laneId: 'l2',
    ));
    final positions = layeredLayout(diagram);
    expect(positions['x']!.dy, 40);
    expect(positions['y']!.dy, 240);
  });
}
