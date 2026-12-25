import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_mapper.dart';

void main() {
  group('BPMN document mapper', () {
    test('round-trips process data and Studio-only layout metadata', () {
      const diagram = BpmnDiagram(
        id: 'process-1',
        name: 'Order process',
        projectId: 'project-1',
        lanes: [BpmnLane(id: 'lane-1', name: 'Sales', order: 0, height: 240)],
        nodes: {
          'start': BpmnNode(
            id: 'start',
            type: BpmnElementType.startEvent,
            x: 40,
            y: 60,
            label: 'Begin',
            laneId: 'lane-1',
          ),
          'end': BpmnNode(
            id: 'end',
            type: BpmnElementType.endEvent,
            x: 360,
            y: 60,
            label: 'Finish',
          ),
        },
        flows: {
          'flow-1': BpmnFlow(
            id: 'flow-1',
            from: 'start',
            to: 'end',
            label: 'Approved',
            condition: 'approved == true',
          ),
        },
        notes: {
          'note-1': BpmnNote(
            id: 'note-1',
            x: 180,
            y: 280,
            text: 'Review this step',
          ),
        },
      );

      final restored = bpmnFromDocument(bpmnToDocument(diagram), revision: 7);

      expect(restored.id, diagram.id);
      expect(restored.name, diagram.name);
      expect(restored.projectId, diagram.projectId);
      expect(restored.revision, 7);
      expect(restored.lanes.single.height, 240);
      expect(restored.nodes['start']?.laneId, 'lane-1');
      expect(restored.nodes['start']?.x, 40);
      expect(restored.flows['flow-1']?.label, 'Approved');
      expect(restored.flows['flow-1']?.condition, 'approved == true');
      expect(restored.notes['note-1']?.text, 'Review this step');
    });

    test('tolerates malformed optional metadata without host model helpers', () {
      final restored = bpmnFromDocument({
        'id': 'process-2',
        'studio': {'layout': 'invalid', 'meta': {'lanes': 'invalid'}},
        'elements': [
          {
            'id': 'start',
            'type': 'START_EVENT',
            'config': 'invalid',
          },
        ],
        'flows': 'invalid',
      });

      expect(restored.nodes['start']?.x, 80);
      expect(restored.nodes['start']?.properties, isEmpty);
      expect(restored.lanes, isEmpty);
      expect(restored.flows, isEmpty);
    });

    test('rejects unknown executable element types instead of dropping them', () {
      expect(
        () => bpmnFromDocument({
          'id': 'process-3',
          'elements': [
            {'id': 'future', 'type': 'FUTURE_ELEMENT'},
          ],
        }),
        throwsA(isA<DocumentFormatException>()),
      );
    });
  });
}
