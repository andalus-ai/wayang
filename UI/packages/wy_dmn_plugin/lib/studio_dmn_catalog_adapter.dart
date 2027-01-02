import 'package:wy_core/core/utils.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_catalog.dart';
import 'package:wy_schema/wy_schema.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

/// Maps Studio's generic definition catalog and repository to the DMN-owned
/// catalog contract. Project selection is captured by Studio composition.
class StudioDmnCatalogAdapter implements DmnCatalogPort {
  const StudioDmnCatalogAdapter(this._repository, {this.projectId});

  final WayangRepository _repository;
  final String? projectId;

  @override
  Future<List<DmnTableSummary>> listTables() async {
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
  Future<DmnTableSummary> createTable(String name) async {
    final table = DmnDecisionTable(
      id: IdGen.next('decision'),
      name: name,
      projectId: projectId,
      inputs: const [
        DmnColumn(
          id: 'in1',
          label: 'Input',
          expression: 'input',
          type: DmnType.string,
        ),
      ],
      outputs: const [
        DmnColumn(id: 'out1', label: 'Result', type: DmnType.string),
      ],
      rules: const [
        DmnRule(id: 'r1', inputEntries: ['-'], outputEntries: ['""']),
      ],
    );
    try {
      await _repository.saveTable(table);
      return DmnTableSummary(
        id: table.id,
        name: table.name,
        hasDraft: true,
        latestVersion: 0,
        projectId: table.projectId,
      );
    } on WayangApiException catch (error) {
      throw DmnCatalogException(error.fullMessage);
    }
  }

  @override
  Future<DmnTableSummary> duplicateTable(DmnDecisionTable source) async {
    final copy = DmnDecisionTable(
      id: IdGen.next('decision'),
      name: '${source.name} (copy)',
      hitPolicy: source.hitPolicy,
      collectAggregator: source.collectAggregator,
      inputs: source.inputs,
      outputs: source.outputs,
      rules: source.rules,
      projectId: source.projectId,
    );
    try {
      await _repository.saveTable(copy);
      return DmnTableSummary(
        id: copy.id,
        name: copy.name,
        hasDraft: true,
        latestVersion: 0,
        projectId: copy.projectId,
      );
    } on WayangApiException catch (error) {
      throw DmnCatalogException(error.fullMessage);
    }
  }

  @override
  Future<void> renameTable(DmnDecisionTable table, String newName) async {
    try {
      await _repository.saveTable(table.copyWith(name: newName));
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
