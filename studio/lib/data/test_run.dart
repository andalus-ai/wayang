import 'dart:convert';

import '../models/wayang.dart' show asList, asMap;

/// One node of a test run: how it ended (COMPLETED, SKIPPED, WAITING, FAILED) and what it added to the run.
class TestStep {
  const TestStep({required this.nodeId, required this.outcome, this.outputs = const {}});
  final String nodeId;
  final String outcome;
  final Map<String, dynamic> outputs;

  factory TestStep.fromJson(Map<String, dynamic> j) =>
      TestStep(nodeId: '${j['nodeId'] ?? ''}', outcome: '${j['outcome'] ?? ''}', outputs: asMap(j['outputs']));
}

/// A call a mock answered instead of the real connector or agent.
class MockCall {
  const MockCall({required this.kind, required this.name, this.config = const {}, this.inputs = const {}});
  final String kind;
  final String name;
  final Map<String, dynamic> config;
  final Map<String, dynamic> inputs;

  factory MockCall.fromJson(Map<String, dynamic> j) => MockCall(
        kind: '${j['kind'] ?? ''}',
        name: '${j['name'] ?? ''}',
        config: asMap(j['config']),
        inputs: asMap(j['inputs']),
      );
}

/// What the server returns for a test run of a draft (`POST /api/v1/test-runs`): nothing in it was stored or sent anywhere.
class TestRunResult {
  const TestRunResult({
    required this.processId,
    required this.status,
    this.error,
    this.steps = const [],
    this.stepsTruncated = false,
    this.variables = const {},
    this.calls = const [],
    this.callsTruncated = false,
    this.mockedConnectors = const [],
    this.mockedAgents = const [],
    this.waiting = const [],
    this.notes = const [],
  });

  final String processId;
  final String status;
  final String? error;
  final List<TestStep> steps;
  final bool stepsTruncated;
  final Map<String, dynamic> variables;
  final List<MockCall> calls;
  final bool callsTruncated;
  final List<String> mockedConnectors;
  final List<String> mockedAgents;
  final List<Map<String, dynamic>> waiting;
  final List<String> notes;

  factory TestRunResult.fromJson(Map<String, dynamic> j) => TestRunResult(
        processId: '${j['processId'] ?? ''}',
        status: '${j['status'] ?? ''}',
        error: j['error'] as String?,
        steps: [for (final s in asList(j['steps'])) TestStep.fromJson(asMap(s))],
        stepsTruncated: j['stepsTruncated'] == true,
        variables: asMap(j['variables']),
        calls: [for (final c in asList(j['calls'])) MockCall.fromJson(asMap(c))],
        callsTruncated: j['callsTruncated'] == true,
        mockedConnectors: [for (final c in asList(j['mockedConnectors'])) '$c'],
        mockedAgents: [for (final c in asList(j['mockedAgents'])) '$c'],
        waiting: [for (final w in asList(j['waiting'])) asMap(w)],
        notes: [for (final n in asList(j['notes'])) '$n'],
      );

  /// The nodes that ran, in order and once each: a skipped node (not on the path taken) is left out, a node that waited and was then
  /// completed counts once. This is what the canvas highlights and the step controls walk through.
  List<String> get executed {
    final seen = <String>{};
    return [
      for (final s in steps)
        if (s.outcome != 'SKIPPED' && seen.add(s.nodeId)) s.nodeId,
    ];
  }

  /// What node [nodeId] added to the run: its last step (a completed wait replaces the parked one).
  Map<String, dynamic> outputsOf(String nodeId) {
    for (var i = steps.length - 1; i >= 0; i--) {
      if (steps[i].nodeId == nodeId) return steps[i].outputs;
    }
    return const {};
  }

  /// How the node ended, or null when it has no step.
  String? outcomeOf(String nodeId) {
    for (var i = steps.length - 1; i >= 0; i--) {
      if (steps[i].nodeId == nodeId) return steps[i].outcome;
    }
    return null;
  }
}

/// A JSON object typed by the person: [value] when it is one (empty text means `{}`), else [error] says what is wrong.
({Map<String, dynamic>? value, String? error}) parseJsonObject(String text) {
  final t = text.trim();
  if (t.isEmpty) return (value: <String, dynamic>{}, error: null);
  try {
    final v = jsonDecode(t);
    if (v is Map) return (value: Map<String, dynamic>.from(v), error: null);
    return (value: null, error: 'Must be a JSON object, like {"key": "value"}');
  } on FormatException catch (e) {
    return (value: null, error: 'Not valid JSON: ${e.message}');
  }
}

/// The request body for a test run. [connectors] are canned responses by connector name and [waits] outputs by node id (a human task
/// or message wait with no entry is parked); empty maps are left out.
Map<String, dynamic> testRunBody({
  required String processId,
  Map<String, dynamic> input = const {},
  Map<String, dynamic> connectors = const {},
  Map<String, dynamic> waits = const {},
}) =>
    {
      'processId': processId,
      'input': input,
      if (connectors.isNotEmpty) 'connectors': connectors,
      if (waits.isNotEmpty) 'waits': waits,
    };
