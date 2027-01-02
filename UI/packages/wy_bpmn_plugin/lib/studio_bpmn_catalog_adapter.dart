import 'package:wy_bpmn_plugin/bpmn_catalog.dart';
import 'package:wy_schema/wy_schema.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

/// Maps Studio's generic definition catalog to the BPMN-owned catalog API.
class StudioBpmnCatalogAdapter implements BpmnCatalogPort {
  const StudioBpmnCatalogAdapter(this._repository, {this.projectId});

  final WayangRepository _repository;
  final String? projectId;

  @override
  Future<List<BpmnProcessSummary>> listProcesses({String? projectId}) async {
    try {
      final summaries = await _repository.listDefinitions(
        DefinitionKind.process,
        projectId: projectId ?? this.projectId,
      );
      return [
        for (final summary in summaries)
          BpmnProcessSummary(
            id: summary.id,
            name: summary.name,
            hasDraft: summary.hasDraft,
            latestVersion: summary.latestVersion,
            projectId: summary.projectId,
          ),
      ];
    } on WayangApiException catch (error) {
      throw BpmnCatalogException(error.fullMessage);
    }
  }

  @override
  Future<void> deleteDraft(String id) async {
    try {
      await _repository.deleteDraft(DefinitionKind.process, id);
    } on WayangApiException catch (error) {
      throw BpmnCatalogException(error.fullMessage);
    }
  }
}
