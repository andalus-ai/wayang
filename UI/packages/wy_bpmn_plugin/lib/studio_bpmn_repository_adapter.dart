import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';
import 'package:wy_schema/wy_schema.dart';

import 'package:wy_studio_core/studio/wayang_repository.dart';
import 'package:wy_network/api/api_client.dart';

/// Studio composition adapter: translates the feature-owned BPMN port to the
/// Studio repository and its API/schema types.
class StudioBpmnRepositoryAdapter implements BpmnRepositoryPort {
  const StudioBpmnRepositoryAdapter(this._repository);

  final WayangRepository _repository;

  @override
  Future<BpmnDiagram> loadDiagram(String id) async {
    try {
      return await _repository.loadDiagram(id);
    } on WayangApiException catch (error) {
      throw BpmnRepositoryException(error.fullMessage);
    }
  }

  @override
  Future<BpmnDiagram> saveDiagram(BpmnDiagram diagram) async {
    try {
      return await _repository.saveDiagram(diagram);
    } on WayangApiException catch (error) {
      throw BpmnRepositoryException(error.fullMessage);
    }
  }

  @override
  Future<List<BpmnDiagnostic>> validateDiagram(BpmnDiagram diagram) async {
    try {
      final report = await _repository.validateDiagram(diagram);
      return [
        for (final item in report.items)
          BpmnDiagnostic(
            severity: item.isError
                ? DiagnosticLevel.error
                : DiagnosticLevel.warning,
            message: item.message,
            nodeId: item.elementId,
          ),
      ];
    } on WayangApiException catch (error) {
      throw BpmnRepositoryException(error.fullMessage);
    }
  }

  @override
  Future<int> publishDiagram(String id) async {
    try {
      final published = await _repository.publish(DefinitionKind.process, id);
      return published.version;
    } on WayangApiException catch (error) {
      throw BpmnRepositoryException(error.fullMessage);
    }
  }

  @override
  Future<String> exportBpmn(String id) async {
    try {
      return await _repository.exportBpmn(id);
    } on WayangApiException catch (error) {
      throw BpmnRepositoryException(error.fullMessage);
    }
  }
}
