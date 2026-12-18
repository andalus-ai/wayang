import 'package:wy_schema/wy_schema.dart';

import '../dmn.dart';

/// Validation findings associated with one imported workbook rule.
class DmnExcelRuleValidation {
  const DmnExcelRuleValidation({
    required this.importedIndex,
    required this.items,
  });

  /// Zero-based position in the imported workbook rules.
  final int importedIndex;
  final List<ValidationItem> items;

  List<ValidationItem> get errors =>
      items.where((item) => item.isError).toList(growable: false);

  List<ValidationItem> get warnings =>
      items.where((item) => !item.isError).toList(growable: false);

  bool get hasErrors => errors.isNotEmpty;
}

/// Splits a candidate-table validation report into imported-rule findings and
/// table-level findings. Items without a matching imported rule ID stay global.
class DmnExcelValidationAnalysis {
  DmnExcelValidationAnalysis._({
    required this.byImportedIndex,
    required this.globalItems,
  });

  factory DmnExcelValidationAnalysis.analyze({
    required List<DmnRule> importedRules,
    required ValidationReport report,
  }) {
    final importedIndexByRuleId = <String, int>{
      for (var index = 0; index < importedRules.length; index++)
        importedRules[index].id: index,
    };
    final byImportedIndex = <int, List<ValidationItem>>{};
    final globalItems = <ValidationItem>[];

    for (final item in report.items) {
      final importedIndex = item.elementId == null
          ? null
          : importedIndexByRuleId[item.elementId];
      if (importedIndex == null) {
        globalItems.add(item);
      } else {
        byImportedIndex.putIfAbsent(importedIndex, () => []).add(item);
      }
    }

    return DmnExcelValidationAnalysis._(
      byImportedIndex: Map.unmodifiable({
        for (final entry in byImportedIndex.entries)
          entry.key: DmnExcelRuleValidation(
            importedIndex: entry.key,
            items: List.unmodifiable(entry.value),
          ),
      }),
      globalItems: List.unmodifiable(globalItems),
    );
  }

  final Map<int, DmnExcelRuleValidation> byImportedIndex;
  final List<ValidationItem> globalItems;

  int get rowErrorCount => _countRows((item) => item.isError);
  int get rowWarningCount => _countRows((item) => !item.isError);

  int get errorCount =>
      rowErrorCount + globalItems.where((item) => item.isError).length;
  int get warningCount =>
      rowWarningCount + globalItems.where((item) => !item.isError).length;

  bool get hasErrors => errorCount > 0;

  int _countRows(bool Function(ValidationItem item) predicate) {
    return byImportedIndex.values
        .expand((row) => row.items)
        .where(predicate)
        .length;
  }
}
