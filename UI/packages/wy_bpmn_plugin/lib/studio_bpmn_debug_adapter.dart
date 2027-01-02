import 'package:wy_bpmn_plugin/bpmn_debug.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_runs/runs/core/run_view.dart';
import 'package:wy_studio_runs/runs/run_events.dart';
import 'package:wy_studio_runs/runs/test_run.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

/// Studio-owned adapter for the BPMN plugin's read-only run/debug capability.
///
/// Runtime API models and websocket transport stay in Studio. The plugin sees
/// only its own stable BPMN DTOs through [BpmnDebugPort].
class StudioBpmnDebugAdapter implements BpmnDebugPort {
  const StudioBpmnDebugAdapter({
    required WayangRepository repository,
    required ApiConfig config,
  }) : _repository = repository,
       _config = config;

  final WayangRepository _repository;
  final ApiConfig _config;

  @override
  Future<List<BpmnRunSummary>> listRuns(
    String processId, {
    int limit = 20,
  }) async {
    try {
      final runs = await _repository.listRuns(
        processId: processId,
        limit: limit,
      );
      return [for (final run in runs) _summary(run)];
    } on WayangApiException catch (error) {
      throw BpmnDebugException(error.fullMessage);
    }
  }

  @override
  Future<BpmnRunSnapshot> getRun(String runId) async {
    try {
      final run = await _repository.getRun(runId);
      return BpmnRunSnapshot(
        id: run.id,
        processId: run.processId,
        version: run.version,
        status: _status(run.status),
        variables: run.variables,
        executedNodes: run.executedNodes,
        waiting: [
          for (final task in run.waiting)
            BpmnWaitingTask(
              nodeId: task.nodeId,
              kind: task.kind,
              title: task.title,
              messageName: task.messageName,
            ),
        ],
        error: run.error,
      );
    } on WayangApiException catch (error) {
      throw BpmnDebugException(error.fullMessage);
    }
  }

  @override
  Stream<BpmnRunEvent> watchRunEvents(String runId) {
    return RunEventsClient(config: _config, fetchTicket: _repository.wsTicket)
        .watch(runId)
        .map(
          (event) => BpmnRunEvent(
            type: event.type,
            runId: event.runId,
            nodeId: event.nodeId,
            time: event.time,
            data: event.data,
          ),
        );
  }

  @override
  Future<BpmnTestRunResult> testRun(BpmnTestRunRequest request) async {
    try {
      final result = await _repository.testRun({
        'processId': request.processId,
        'input': request.input,
        if (request.connectors.isNotEmpty) 'connectors': request.connectors,
        if (request.waits.isNotEmpty) 'waits': request.waits,
      });
      return _testResult(result);
    } on WayangApiException catch (error) {
      throw BpmnDebugException(error.fullMessage);
    }
  }

  static BpmnRunSummary _summary(RunView run) => BpmnRunSummary(
    id: run.id,
    processId: run.processId,
    version: run.version,
    status: _status(run.status),
    startedAt: run.startedAt,
  );

  static BpmnRunStatus _status(RunStatus status) => switch (status) {
    RunStatus.running => BpmnRunStatus.running,
    RunStatus.waiting => BpmnRunStatus.waiting,
    RunStatus.completed => BpmnRunStatus.completed,
    RunStatus.failed => BpmnRunStatus.failed,
    RunStatus.cancelled => BpmnRunStatus.cancelled,
  };

  static BpmnTestRunResult _testResult(TestRunResult result) =>
      BpmnTestRunResult(
        processId: result.processId,
        status: result.status,
        error: result.error,
        steps: [
          for (final step in result.steps)
            BpmnTestStep(
              nodeId: step.nodeId,
              outcome: step.outcome,
              outputs: step.outputs,
            ),
        ],
        stepsTruncated: result.stepsTruncated,
        variables: result.variables,
        calls: [
          for (final call in result.calls)
            BpmnMockCall(
              kind: call.kind,
              name: call.name,
              config: call.config,
              inputs: call.inputs,
            ),
        ],
        callsTruncated: result.callsTruncated,
        waiting: [
          for (final task in result.waiting)
            BpmnWaitingTask(
              nodeId: '${task['nodeId'] ?? ''}',
              kind: '${task['kind'] ?? 'human'}',
              title: task['title'] as String?,
              messageName: task['messageName'] as String?,
            ),
        ],
        notes: result.notes,
      );
}
