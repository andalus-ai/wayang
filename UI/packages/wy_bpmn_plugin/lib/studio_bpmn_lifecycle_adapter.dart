import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_lifecycle.dart';
import 'package:wy_core/core/utils.dart' show IdGen;
import 'package:wy_bpmn_plugin/bpmn_mapper.dart' show bpmnFromDocument;

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

/// Studio adapter for process lifecycle operations backed by draft persistence.
class StudioBpmnLifecycleAdapter implements BpmnLifecyclePort {
  const StudioBpmnLifecycleAdapter(this._repository);

  final WayangRepository _repository;

  @override
  Future<BpmnDiagram> createProcess({
    required String name,
    String? projectId,
  }) async {
    final diagram = BpmnDiagram(
      id: IdGen.next('process'),
      name: name,
      projectId: projectId,
    );
    return _save(diagram);
  }

  @override
  Future<BpmnDiagram> importProcess(
    String xml, {
    String? name,
    String? projectId,
  }) async {
    try {
      final document = await _repository.importBpmn(xml);
      final imported = bpmnFromDocument(document);
      return await _save(
        _copyDiagram(
          imported,
          id: IdGen.next('process'),
          name: name ?? imported.name,
          projectId: projectId ?? imported.projectId,
          revision: null,
        ),
      );
    } on WayangApiException catch (error) {
      throw BpmnLifecycleException(error.fullMessage);
    }
  }

  @override
  Future<BpmnDiagram> duplicateProcess(BpmnDiagram source) {
    return _save(
      _copyDiagram(
        source,
        id: IdGen.next('process'),
        name: 'Copy of ${source.name}',
        revision: null,
      ),
    );
  }

  @override
  Future<BpmnDiagram> renameProcess(BpmnDiagram source, String name) {
    return _save(source.copyWith(name: name));
  }

  Future<BpmnDiagram> _save(BpmnDiagram diagram) async {
    try {
      return await _repository.saveDiagram(diagram);
    } on WayangApiException catch (error) {
      throw BpmnLifecycleException(error.fullMessage);
    }
  }
}

BpmnDiagram _copyDiagram(
  BpmnDiagram source, {
  required String id,
  required String name,
  String? projectId,
  int? revision,
}) => BpmnDiagram(
  id: id,
  name: name,
  lanes: source.lanes,
  nodes: source.nodes,
  flows: source.flows,
  notes: source.notes,
  revision: revision,
  projectId: projectId ?? source.projectId,
  mcp: source.mcp,
);
