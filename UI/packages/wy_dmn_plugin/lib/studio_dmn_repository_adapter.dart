import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_repository.dart';
import 'package:wy_schema/wy_schema.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

/// Studio composition adapter: translates the feature-owned DMN port to the
/// Studio repository and its API/schema types.
class StudioDmnRepositoryAdapter implements DmnRepositoryPort {
  const StudioDmnRepositoryAdapter(this._repository);

  final WayangRepository _repository;

  @override
  Future<DmnDecisionTable> loadTable(String id) async {
    try {
      return await _repository.loadTable(id);
    } on WayangApiException catch (error) {
      throw DmnRepositoryException(error.fullMessage);
    }
  }

  @override
  Future<DmnDecisionTable> saveTable(DmnDecisionTable table) async {
    try {
      return await _repository.saveTable(table);
    } on WayangApiException catch (error) {
      throw DmnRepositoryException(error.fullMessage);
    }
  }

  @override
  Future<ValidationReport> validateTable(DmnDecisionTable table) async {
    try {
      return await _repository.validateTable(table);
    } on WayangApiException catch (error) {
      throw DmnRepositoryException(error.fullMessage);
    }
  }

  @override
  Future<int> publishTable(String id) async {
    try {
      final published = await _repository.publish(DefinitionKind.decision, id);
      return published.version;
    } on WayangApiException catch (error) {
      throw DmnRepositoryException(error.fullMessage);
    }
  }
}
