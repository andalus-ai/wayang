import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_repository.dart';
import 'package:wy_schema/wy_schema.dart';

/// Minimal deterministic host for controller tests; no Studio or network code.
class FakeDmnRepository implements DmnRepositoryPort {
  @override
  Future<DmnDecisionTable> loadTable(String id) async {
    throw UnimplementedError('The test seeds the editor state directly.');
  }

  @override
  Future<DmnDecisionTable> saveTable(DmnDecisionTable table) async => table;

  @override
  Future<ValidationReport> validateTable(DmnDecisionTable table) =>
      Future.error(UnimplementedError());

  @override
  Future<int> publishTable(String id) async => 1;
}
