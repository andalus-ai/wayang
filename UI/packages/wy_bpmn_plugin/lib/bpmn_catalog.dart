/// A host-neutral summary used by the BPMN process picker.
class BpmnProcessSummary {
  const BpmnProcessSummary({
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

/// Catalog operations are separate from the single-process editor persistence
/// contract. The plugin owns this API; each host adapts its definition catalog.
abstract interface class BpmnCatalogPort {
  Future<List<BpmnProcessSummary>> listProcesses({String? projectId});

  /// Deletes only the mutable draft; published versions remain immutable.
  Future<void> deleteDraft(String id);
}

/// Host failures translated into a stable, user-presentable catalog error.
class BpmnCatalogException implements Exception {
  const BpmnCatalogException(this.message);

  final String message;

  @override
  String toString() => message;
}
