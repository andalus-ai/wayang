import 'package:wy_dmn_plugin/dmn_catalog.dart';
import 'package:wy_schema/wy_schema.dart';

import '../api/api_client.dart';
import 'wayang_repository.dart';

/// Maps Studio's generic definition catalog to the DMN-owned catalog contract.
class StudioDmnCatalogAdapter implements DmnCatalogPort {
  const StudioDmnCatalogAdapter(this._repository);

  final WayangRepository _repository;

  @override
  Future<List<DmnTableSummary>> listTables({String? projectId}) async {
    try {
      final summaries = await _repository.listDefinitions(
        DefinitionKind.decision,
        projectId: projectId,
      );
      return [
        for (final summary in summaries)
          DmnTableSummary(
            id: summary.id,
            name: summary.name,
            hasDraft: summary.hasDraft,
            latestVersion: summary.latestVersion,
            projectId: summary.projectId,
          ),
      ];
    } on WayangApiException catch (error) {
      throw DmnCatalogException(error.fullMessage);
    }
  }

  @override
  Future<void> deleteDraft(String id) async {
    try {
      await _repository.deleteDraft(DefinitionKind.decision, id);
    } on WayangApiException catch (error) {
      throw DmnCatalogException(error.fullMessage);
    }
  }
}
