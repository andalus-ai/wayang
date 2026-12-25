import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/wy_bpmn_plugin.dart';

void main() {
  group('BpmnElementType', () {
    test('round-trips supported wire names', () {
      for (final type in BpmnElementType.values) {
        expect(BpmnElementType.tryFromWire(type.wireName), type);
      }
    });

    test('does not guess unknown server element types', () {
      expect(BpmnElementType.tryFromWire('FUTURE_ELEMENT'), isNull);
    });
  });

  test('diagram operations preserve node and flow consistency', () {
    const start = BpmnNode(
      id: 'start',
      type: BpmnElementType.startEvent,
      x: 10,
      y: 20,
    );
    const task = BpmnNode(
      id: 'task',
      type: BpmnElementType.serviceTask,
      x: 100,
      y: 20,
    );

    final diagram = BpmnDiagram.empty
        .copyWith(name: 'Order process')
        .addNode(start)
        .addNode(task)
        .connect(const BpmnFlow(id: 'flow-1', from: 'start', to: 'task'));

    expect(diagram.nodeCount, 2);
    expect(diagram.flowsFrom('start').single.to, 'task');

    final withoutTask = diagram.removeNode('task');
    expect(withoutTask.nodes.keys, contains('start'));
    expect(withoutTask.flows, isEmpty);
  });
}
