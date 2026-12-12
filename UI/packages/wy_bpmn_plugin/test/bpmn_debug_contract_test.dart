import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn_debug.dart';

void main() {
  test('run snapshot keeps runtime data in plugin-owned DTOs', () {
    const run = BpmnRunSnapshot(
      id: 'run-1',
      processId: 'orders',
      version: 3,
      status: BpmnRunStatus.waiting,
      variables: {'review.approved': true},
      executedNodes: ['start', 'review'],
      waiting: [
        BpmnWaitingTask(
          nodeId: 'review',
          kind: 'USER_TASK',
          title: 'Review order',
        ),
      ],
    );

    expect(run.status, BpmnRunStatus.waiting);
    expect(run.variables['review.approved'], isTrue);
    expect(run.waiting.single.title, 'Review order');
  });

  test('test result excludes skipped nodes and returns latest node output', () {
    const result = BpmnTestRunResult(
      processId: 'orders',
      status: 'COMPLETED',
      steps: [
        BpmnTestStep(nodeId: 'start', outcome: 'COMPLETED'),
        BpmnTestStep(
          nodeId: 'review',
          outcome: 'WAITING',
          outputs: {'approved': false},
        ),
        BpmnTestStep(nodeId: 'review', outcome: 'COMPLETED',
            outputs: {'approved': true}),
        BpmnTestStep(nodeId: 'unused', outcome: 'SKIPPED'),
      ],
    );

    expect(result.executed, ['start', 'review']);
    expect(result.outputsOf('review'), {'approved': true});
    expect(result.outputsOf('missing'), isEmpty);
  });

  test('run events expose overflow without a transport dependency', () {
    final event = BpmnRunEvent(
      type: 'OVERFLOW',
      runId: 'run-1',
      time: DateTime.utc(2026, 12, 12),
    );

    expect(event.isOverflow, isTrue);
    expect(event.nodeId, isNull);
  });
}
