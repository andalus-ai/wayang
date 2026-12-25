import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';

import 'support/fake_bpmn_repository.dart';

void main() {
  test('flow label changes are undoable and unchanged labels are no-ops', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    final b = c.addNode(BpmnElementType.userTask, 300, 10);
    c.startConnection(a, Offset.zero); c.completeConnection(b);
    final flow = c.state.diagram.flowList.single;
    c.setFlowLabel(flow.id, 'approved');
    expect(c.state.diagram.flows[flow.id]!.label, 'approved');
    c.setFlowLabel(flow.id, 'approved');
    c.undo();
    expect(c.state.diagram.flows[flow.id]!.label, '');
    c.setFlowLabel('missing', 'x');
    c.dispose();
  });

  test('node rename no-op does not add undo history', () {
    final c = BpmnController(FakeBpmnRepository(), '');
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    c.updateNodeLabel(a, 'Review');
    c.updateNodeLabel(a, 'Review');
    expect(c.state.diagram.node(a)!.label, 'Review');
    c.undo();
    expect(c.state.diagram.node(a)!.label, isNot('Review'));
    c.dispose();
  });
}
