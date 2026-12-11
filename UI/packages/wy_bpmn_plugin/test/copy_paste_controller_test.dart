import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';

import 'support/fake_bpmn_repository.dart';

BpmnController _controller() => BpmnController(FakeBpmnRepository(), '');

void main() {
  test('copy takes the selection and only flows between its members', () {
    final c = _controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    final b = c.addNode(BpmnElementType.userTask, 300, 10);
    final out = c.addNode(BpmnElementType.endEvent, 600, 10);
    c.startConnection(a, Offset.zero); c.completeConnection(b);
    c.startConnection(b, Offset.zero); c.completeConnection(out);
    c.selectNodes([a, b]);
    final clip = c.copySelection()!;
    expect(clip.nodes.length, 2);
    expect(clip.flows.length, 1);
    c.clearSelection();
    expect(c.copySelection(), isNull);
    c.dispose();
  });

  test('paste nudges successive copies away from existing nodes', () {
    final c = _controller();
    final a = c.addNode(BpmnElementType.userTask, 10, 10);
    c.selectNodes([a]);
    final clip = c.copySelection()!;
    c.pasteClip(clip);
    var n = c.state.diagram.node(c.state.selectedNodeIds.single)!;
    expect((n.x, n.y), (50, 50));
    c.pasteClip(clip);
    n = c.state.diagram.node(c.state.selectedNodeIds.single)!;
    expect((n.x, n.y), (90, 90));
    c.dispose();
  });

  test('paste at a point assigns new ids and preserves internal flows', () {
    final c = _controller();
    final a = c.addNode(BpmnElementType.userTask, 100, 100);
    final b = c.addNode(BpmnElementType.userTask, 400, 100);
    c.startConnection(a, Offset.zero); c.completeConnection(b);
    c.selectNodes([a, b]);
    final clip = c.copySelection()!;
    c.pasteClip(clip, at: const Offset(1000, 500));
    final pasted = c.state.selectedNodeIds;
    expect(pasted.length, 2);
    expect(pasted.intersection({a, b}), isEmpty);
    final xs = pasted.map((id) => c.state.diagram.node(id)!.x).toList()..sort();
    expect(xs, [1000, 1300]);
    expect(c.state.diagram.flowList.length, 2);
    c.undo();
    expect(c.state.diagram.nodeCount, 2);
    c.dispose();
  });

  test('clip pastes into another controller with node type preserved', () {
    final from = _controller();
    final a = from.addNode(BpmnElementType.serviceTask, 10, 10);
    from.selectNodes([a]);
    final clip = from.copySelection()!;
    final to = _controller();
    to.pasteClip(clip, at: const Offset(200, 200));
    final n = to.state.diagram.node(to.state.selectedNodeIds.single)!;
    expect(n.type, BpmnElementType.serviceTask);
    expect((n.x, n.y), (200, 200));
    from.dispose(); to.dispose();
  });

  test('an empty clip does nothing', () {
    final c = _controller();
    c.pasteClip(const BpmnClip([], []));
    expect(c.state.diagram.nodeCount, 0);
    c.dispose();
  });
}
