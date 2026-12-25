import 'bpmn.dart';

/// Persistence and server operations required by the BPMN editor.
///
/// The plugin owns this narrow capability contract. Hosts adapt their own
/// repositories and transport models to it; the editor never imports a host
/// repository, API client, or definition-kind enum.
abstract interface class BpmnRepositoryPort {
  Future<BpmnDiagram> loadDiagram(String id);

  Future<BpmnDiagram> saveDiagram(BpmnDiagram diagram);

  Future<List<BpmnDiagnostic>> validateDiagram(BpmnDiagram diagram);

  Future<int> publishDiagram(String id);

  Future<String> exportBpmn(String id);
}

/// Host failures translated into a stable, user-presentable editor error.
class BpmnRepositoryException implements Exception {
  const BpmnRepositoryException(this.message);

  final String message;

  @override
  String toString() => message;
}
