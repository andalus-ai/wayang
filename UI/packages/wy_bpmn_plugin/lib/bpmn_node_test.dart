import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';

/// Stable plugin-owned request for a confirmed, read-only connector probe.
class BpmnNodeTestRequest {
  const BpmnNodeTestRequest({
    required this.connector,
    required this.config,
    required this.inputs,
    required this.confirmed,
  });

  final String connector;
  final Map<String, dynamic> config;
  final Map<String, dynamic> inputs;
  final bool confirmed;

  Map<String, dynamic> toJson() => {
        'connector': connector,
        'config': config,
        'inputs': inputs,
        'confirm': confirmed,
      };
}

/// Result of a node probe. The output remains JSON-shaped because connector
/// outputs are defined by the connector, not by the BPMN editor.
class BpmnNodeTestResult {
  const BpmnNodeTestResult({required this.output});

  final Object? output;
}

/// Host capability for making a real, explicitly confirmed read-only call.
/// The host owns authentication, transport, tenant context and API errors.
abstract interface class BpmnNodeTestPort {
  Future<BpmnNodeTestResult> testNode(BpmnNodeTestRequest request);
}

class BpmnNodeTestException implements Exception {
  const BpmnNodeTestException(this.message);
  final String message;

  @override
  String toString() => message;
}

/// Required host injection. A missing host implementation fails explicitly.
final bpmnNodeTestPortProvider = Provider<BpmnNodeTestPort>(
  (ref) => throw StateError('BpmnNodeTestPort was not provided by the host'),
);

/// Last successful probe output per node, retained for the editor session.
final lastNodeTestOutputProvider =
    StateProvider.family<Object?, String>((ref, nodeId) => null);

/// Mirrors the server's read-only allow-list to decide whether to show the
/// probe affordance. The server independently enforces this policy.
bool canTestBpmnNode(Map<String, dynamic> props) {
  final connector = props['connector'];
  if (connector is! String) return false;
  final op = props['operation'];
  switch (connector) {
    case 'http':
      return '${props['method'] ?? 'GET'}'.toUpperCase() == 'GET';
    case 'github':
      return op == 'getIssue' || op == 'listIssues';
    case 'notion':
      return op == 'queryDatabase';
    case 'gcal':
      return op == 'list';
    case 'gsheets':
      return op == 'read';
    case 'trello':
      return op == 'listCards';
    case 'todoist':
      return op == 'listTasks';
    case 'linear':
      return op == 'listIssues';
    case 'airtable':
      return op == 'listRecords';
    case 'mcp':
      return op == 'listTools';
    case 'soap':
      return props['mode'] == 'describe';
    default:
      return false;
  }
}

/// Builds only connector configuration. Mapping and execution-policy fields
/// are deliberately excluded from the real connector probe.
BpmnNodeTestRequest bpmnNodeTestRequest(
  Map<String, dynamic> props,
  Map<String, dynamic> inputs, {
  required bool confirmed,
}) {
  const runOnly = {
    'connector', 'inputs', 'inputMapping', 'outputMapping', 'outputMode',
    'omitNull', 'retries', 'retryDelayMs', 'timeoutMs', 'onError',
  };
  return BpmnNodeTestRequest(
    connector: '${props['connector']}',
    config: {
      for (final entry in props.entries)
        if (!runOnly.contains(entry.key)) entry.key: entry.value,
      if (props['timeoutMs'] != null) 'timeoutMs': props['timeoutMs'],
    },
    inputs: inputs,
    confirmed: confirmed,
  );
}
