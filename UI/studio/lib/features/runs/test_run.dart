import 'dart:convert';

import '../../models/wayang.dart' show asList, asMap;

/// One node of a test run: how it ended (COMPLETED, SKIPPED, WAITING, FAILED) and what it added to the run.
class TestStep {
  const TestStep(
      {required this.nodeId, required this.outcome, this.outputs = const {}});
  final String nodeId;
  final String outcome;
  final Map<String, dynamic> outputs;

  factory TestStep.fromJson(Map<String, dynamic> j) => TestStep(
      nodeId: '${j['nodeId'] ?? ''}',
      outcome: '${j['outcome'] ?? ''}',
      outputs: asMap(j['outputs']));
}

/// A call a mock answered instead of the real connector or agent.
class MockCall {
  const MockCall(
      {required this.kind,
      required this.name,
      this.config = const {},
      this.inputs = const {}});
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
        steps: [
          for (final s in asList(j['steps'])) TestStep.fromJson(asMap(s))
        ],
        stepsTruncated: j['stepsTruncated'] == true,
        variables: asMap(j['variables']),
        calls: [
          for (final c in asList(j['calls'])) MockCall.fromJson(asMap(c))
        ],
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

  /// The messages after each top-level step of a pipeline test run (node `eip`), in order; empty for anything else.
  List<PipelineStepTrace> get pipelineTrace => [
        for (final t in asList(outputsOf('eip')['trace']))
          PipelineStepTrace.fromJson(asMap(t))
      ];

  /// The messages a pipeline test run ended with.
  List<Map<String, dynamic>> get pipelineMessages =>
      [for (final m in asList(outputsOf('eip')['messages'])) asMap(m)];

  /// What the agent of an agent test run was asked (its rendered prompt), or null when it was never called.
  String? get agentPrompt {
    for (final c in calls) {
      if (c.kind == 'agent')
        return c.inputs['prompt'] == null ? null : '${c.inputs['prompt']}';
    }
    return null;
  }

  /// The canned reply the mocked model gave, or null.
  String? get agentReply {
    final o = outputsOf('agent')['output'];
    return o == null ? null : '$o';
  }

  /// How the node ended, or null when it has no step.
  String? outcomeOf(String nodeId) {
    for (var i = steps.length - 1; i >= 0; i--) {
      if (steps[i].nodeId == nodeId) return steps[i].outcome;
    }
    return null;
  }
}

/// The messages after one top-level step of a pipeline: how many there were and the first few (the server bounds both).
class PipelineStepTrace {
  const PipelineStepTrace(
      {required this.index,
      required this.step,
      required this.count,
      this.messages = const []});
  final int index;
  final String step;
  final int count;
  final List<Map<String, dynamic>> messages;

  factory PipelineStepTrace.fromJson(Map<String, dynamic> j) =>
      PipelineStepTrace(
        index: (j['index'] as num?)?.toInt() ?? 0,
        step: '${j['step'] ?? ''}',
        count: (j['count'] as num?)?.toInt() ?? 0,
        messages: [for (final m in asList(j['messages'])) asMap(m)],
      );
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

/// The request body for a test run of one pipeline: [message] is the body of the message sent in.
Map<String, dynamic> pipelineTestBody(
        {required String pipelineId,
        Object? message,
        Map<String, dynamic> connectors = const {}}) =>
    {
      'pipelineId': pipelineId,
      'message': message ?? <String, dynamic>{},
      if (connectors.isNotEmpty) 'connectors': connectors,
    };

/// The request body for a test run of one agent: [input] are the variables its prompt template reads, [reply] the canned model answer.
Map<String, dynamic> agentTestBody(
        {required String agentId,
        Map<String, dynamic> input = const {},
        String reply = ''}) =>
    {
      'agentId': agentId,
      'input': input,
      if (reply.trim().isNotEmpty) 'defaultAgentReply': reply,
    };
