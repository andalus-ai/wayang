import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';

import 'support/fake_bpmn_repository.dart';

void main() {
  test('undoing to the last saved diagram clears dirty state', () async {
    final controller = BpmnController(FakeBpmnRepository(), '');
    final nodeId = controller.addNode(BpmnElementType.userTask, 100, 100);
    expect(await controller.save(), isTrue);
    expect(controller.state.dirty, isFalse);

    controller.selectNode(nodeId);
    controller.nudgeSelected(20, 0);
    expect(controller.state.dirty, isTrue);

    controller.undo();
    expect(controller.state.diagram.node(nodeId)!.x, 100);
    expect(controller.state.dirty, isFalse);

    controller.redo();
    expect(controller.state.diagram.node(nodeId)!.x, 120);
    expect(controller.state.dirty, isTrue);
    controller.dispose();
  });

  test('undoing to the published diagram restores its published version', () async {
    final controller = BpmnController(FakeBpmnRepository(), '');
    final nodeId = controller.addNode(BpmnElementType.userTask, 100, 100);
    await controller.publish();
    expect(controller.state.dirty, isFalse);
    expect(controller.state.publishedVersion, 1);

    controller.selectNode(nodeId);
    controller.nudgeSelected(20, 0);
    expect(controller.state.publishedVersion, isNull);

    controller.undo();
    expect(controller.state.dirty, isFalse);
    expect(controller.state.publishedVersion, 1);
    controller.dispose();
  });
}
