import 'bpmn.dart';

/// Process-level authoring operations owned by the BPMN plugin.
///
/// Hosts implement these operations using their own persistence and transport
/// APIs. Creating or importing a process stores an initial draft; publishing
/// remains a separate operation on [BpmnRepositoryPort].
abstract interface class BpmnLifecyclePort {
  Future<BpmnDiagram> createProcess({
    required String name,
    String? projectId,
  });

  /// Imports BPMN 2.0 XML and persists the resulting native process as a new
  /// draft. The import endpoint itself is non-persistent.
  Future<BpmnDiagram> importProcess(
    String xml, {
    String? name,
    String? projectId,
  });

  /// Copies a diagram into a new process identity and initial draft.
  Future<BpmnDiagram> duplicateProcess(BpmnDiagram source);

  /// Saves a renamed draft. If [source] has no draft revision, this creates
  /// the first draft while preserving its published version history.
  Future<BpmnDiagram> renameProcess(BpmnDiagram source, String name);
}

/// Host failures translated into a stable, user-presentable lifecycle error.
class BpmnLifecycleException implements Exception {
  const BpmnLifecycleException(this.message);

  final String message;

  @override
  String toString() => message;
}
