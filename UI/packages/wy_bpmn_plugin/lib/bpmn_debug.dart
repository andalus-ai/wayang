/// Host-neutral debug and draft-test-run contracts for the BPMN editor.
///
/// The plugin owns these DTOs and the capability interface. A host adapts its
/// runtime repository, event transport, and API models to this contract.
enum BpmnRunStatus { running, waiting, completed, failed, cancelled }

class BpmnRunSummary {
  const BpmnRunSummary({
    required this.id,
    required this.processId,
    required this.version,
    required this.status,
    this.startedAt,
  });

  final String id;
  final String processId;
  final int version;
  final BpmnRunStatus status;
  final DateTime? startedAt;
}

class BpmnWaitingTask {
  const BpmnWaitingTask({
    required this.nodeId,
    required this.kind,
    this.title,
    this.messageName,
  });

  final String nodeId;
  final String kind;
  final String? title;
  final String? messageName;
}

class BpmnRunSnapshot {
  const BpmnRunSnapshot({
    required this.id,
    required this.processId,
    required this.version,
    required this.status,
    this.variables = const {},
    this.executedNodes = const [],
    this.waiting = const [],
    this.error,
  });

  final String id;
  final String processId;
  final int version;
  final BpmnRunStatus status;
  final Map<String, dynamic> variables;
  final List<String> executedNodes;
  final List<BpmnWaitingTask> waiting;
  final String? error;
}

class BpmnRunEvent {
  const BpmnRunEvent({
    required this.type,
    required this.runId,
    this.nodeId,
    this.time,
    this.data,
  });

  final String type;
  final String runId;
  final String? nodeId;
  final DateTime? time;
  final Object? data;

  bool get isOverflow => type == 'OVERFLOW';
}

class BpmnTestRunRequest {
  const BpmnTestRunRequest({
    required this.processId,
    this.input = const {},
    this.connectors = const {},
    this.waits = const {},
  });

  final String processId;
  final Map<String, dynamic> input;
  final Map<String, dynamic> connectors;
  final Map<String, dynamic> waits;
}

class BpmnTestStep {
  const BpmnTestStep({
    required this.nodeId,
    required this.outcome,
    this.outputs = const {},
  });

  final String nodeId;
  final String outcome;
  final Map<String, dynamic> outputs;
}

class BpmnMockCall {
  const BpmnMockCall({
    required this.kind,
    required this.name,
    this.config = const {},
    this.inputs = const {},
  });

  final String kind;
  final String name;
  final Map<String, dynamic> config;
  final Map<String, dynamic> inputs;
}

/// A draft test result. This is an ephemeral simulation result, not a persisted
/// workflow run and not evidence that real connectors or credentials work.
class BpmnTestRunResult {
  const BpmnTestRunResult({
    required this.processId,
    required this.status,
    this.error,
    this.steps = const [],
    this.stepsTruncated = false,
    this.variables = const {},
    this.calls = const [],
    this.callsTruncated = false,
    this.waiting = const [],
    this.notes = const [],
  });

  final String processId;
  final String status;
  final String? error;
  final List<BpmnTestStep> steps;
  final bool stepsTruncated;
  final Map<String, dynamic> variables;
  final List<BpmnMockCall> calls;
  final bool callsTruncated;
  final List<BpmnWaitingTask> waiting;
  final List<String> notes;

  List<String> get executed {
    final seen = <String>{};
    return [
      for (final step in steps)
        if (step.outcome != 'SKIPPED' && seen.add(step.nodeId)) step.nodeId,
    ];
  }

  Map<String, dynamic> outputsOf(String nodeId) {
    for (var i = steps.length - 1; i >= 0; i--) {
      if (steps[i].nodeId == nodeId) return steps[i].outputs;
    }
    return const {};
  }
}

/// The BPMN plugin's read-only run inspection and draft simulation capability.
/// Hosts provide this port; the plugin must not import host repositories,
/// run-view models, API clients, or websocket implementations.
abstract interface class BpmnDebugPort {
  Future<List<BpmnRunSummary>> listRuns(
    String processId, {
    int limit = 20,
  });

  Future<BpmnRunSnapshot> getRun(String runId);

  Stream<BpmnRunEvent> watchRunEvents(String runId);

  Future<BpmnTestRunResult> testRun(BpmnTestRunRequest request);
}

/// Stable, user-presentable failure translated by the host adapter.
class BpmnDebugException implements Exception {
  const BpmnDebugException(this.message);

  final String message;

  @override
  String toString() => message;
}
