import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_repository.dart';
import 'package:wy_schema/wy_schema.dart';

/// Minimal deterministic host for controller tests; no Studio or network code.
class FakeDmnRepository implements DmnRepositoryPort {
  FakeDmnRepository({this.onValidate});

  final Future<ValidationReport> Function(DmnDecisionTable table)? onValidate;

  @override
  Future<DmnDecisionTable> loadTable(String id) async {
    throw UnimplementedError('The test seeds the editor state directly.');
  }

  @override
  Future<DmnDecisionTable> saveTable(DmnDecisionTable table) async => table;

  @override
  Future<ValidationReport> validateTable(DmnDecisionTable table) =>
      onValidate?.call(table) ??
      Future.value(const ValidationReport(valid: true, items: []));

  @override
  Future<int> publishTable(String id) async => 1;
}
