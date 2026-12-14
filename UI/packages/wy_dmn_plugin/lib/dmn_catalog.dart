import 'dmn.dart';

/// A host-neutral summary used by the DMN table picker.
class DmnTableSummary {
  const DmnTableSummary({
    required this.id,
    required this.name,
    required this.hasDraft,
    required this.latestVersion,
    this.projectId,
  });

  final String id;
  final String name;
  final bool hasDraft;
  final int latestVersion;
  final String? projectId;

  bool get isPublished => latestVersion > 0;
}

/// Catalog operations are deliberately separate from the single-table editor
/// persistence contract. Hosts adapt their definition catalog to this API.
abstract interface class DmnCatalogPort {
  Future<List<DmnTableSummary>> listTables();

  Future<DmnTableSummary> createTable(String name);

  Future<DmnTableSummary> duplicateTable(DmnDecisionTable source);

  Future<void> renameTable(DmnDecisionTable table, String newName);

  /// Deletes only the mutable draft; published versions remain immutable.
  Future<void> deleteDraft(String id);
}

/// Host failures translated into a stable, user-presentable catalog error.
class DmnCatalogException implements Exception {
  const DmnCatalogException(this.message);

  final String message;

  @override
  String toString() => message;
}
