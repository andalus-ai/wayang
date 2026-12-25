import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/selection.dart';

void main() {
  test('lane layout and lookup respect ordered lane heights', () {
    const lanes = [
      BpmnLane(id: 'a', name: 'A', order: 0, height: 200),
      BpmnLane(id: 'b', name: 'B', order: 1, height: 300),
    ];
    final sorted = [...lanes];
    final tops = laneLayout(sorted).tops;
    expect(tops, [0, 200]);
    expect(laneIdForY(sorted, tops, 50), 'a');
    expect(laneIdForY(sorted, tops, 250), 'b');
    expect(laneIdForY(sorted, tops, 9000), 'b');
    expect(laneIdForY(const [], const [0], 10), isNull);
  });

  test('lane membership uses the vertical centre of each node', () {
    final diagram = BpmnDiagram.empty.copyWith(lanes: const [
      BpmnLane(id: 'a', name: 'A', order: 0, height: 200),
      BpmnLane(id: 'b', name: 'B', order: 1, height: 200),
    ]).addNode(const BpmnNode(
      id: 'one', type: BpmnElementType.userTask, x: 0, y: 150,
    )).addNode(const BpmnNode(
      id: 'two', type: BpmnElementType.userTask, x: 0, y: 170,
    ));
    expect(lanesForNodes(diagram, ['one', 'two']), {'one': 'a', 'two': 'b'});
  });

  test('rectangle selection handles either drag direction', () {
    final diagram = BpmnDiagram.empty
      .addNode(const BpmnNode(id: 'a', type: BpmnElementType.userTask, x: 100, y: 100))
      .addNode(const BpmnNode(id: 'b', type: BpmnElementType.userTask, x: 600, y: 100));
    expect(nodesInRect(diagram, rectBetween(const Offset(90, 90), const Offset(150, 130))), {'a'});
    expect(nodesInRect(diagram, rectBetween(const Offset(700, 400), Offset.zero)), {'a', 'b'});
    expect(nodesInRect(diagram, rectBetween(const Offset(300, 300), const Offset(400, 400))), isEmpty);
  });

  test('grid snapping and keyboard nudge steps are deterministic', () {
    expect(snapToGrid(29, 20), 20);
    expect(snapToGrid(31, 20), 40);
    expect(snapToGrid(-9, 20), 0);
    expect(snapToGrid(-11, 20), -20);
    expect(snapToGrid(33.3, 0), 33.3);
    expect(nudgeStep(fine: false), 20);
    expect(nudgeStep(fine: true), 1);
    expect(nudgeStep(fine: false, grid: 10), 10);
  });
}
