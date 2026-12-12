import 'package:wy_schema/wy_schema.dart';

import 'dmn.dart';

/// Persistence and server operations required by the DMN editor.
///
/// The plugin owns this narrow capability contract. Host applications adapt
/// their repositories and transport models to it; DMN UI code must not depend
/// on a host repository, API client, or definition-kind enum.
abstract interface class DmnRepositoryPort {
  Future<DmnDecisionTable> loadTable(String id);

  Future<DmnDecisionTable> saveTable(DmnDecisionTable table);

  Future<ValidationReport> validateTable(DmnDecisionTable table);

  /// Publishes the current draft and returns its immutable version number.
  Future<int> publishTable(String id);
}

/// Host failures translated into a stable, user-presentable editor error.
class DmnRepositoryException implements Exception {
  const DmnRepositoryException(this.message);

  final String message;

  @override
  String toString() => message;
}
