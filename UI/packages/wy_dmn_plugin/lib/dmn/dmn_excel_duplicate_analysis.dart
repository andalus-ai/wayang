import 'dart:convert';

import '../dmn.dart';

/// Describes why an imported rule duplicates a rule already in the table or
/// an earlier row in the same workbook.
class DmnExcelRuleDuplicate {
  const DmnExcelRuleDuplicate({
    required this.importedIndex,
    this.existingRuleIds = const [],
    this.earlierImportedIndexes = const [],
  });

  /// Zero-based position in the imported workbook rules.
  final int importedIndex;
  final List<String> existingRuleIds;
  final List<int> earlierImportedIndexes;

  bool get matchesExisting => existingRuleIds.isNotEmpty;
  bool get repeatsImport => earlierImportedIndexes.isNotEmpty;
}

/// Read-only duplicate analysis. Rule annotations and generated IDs are
/// deliberately excluded: duplicate identity is the ordered input/output
/// expression tuple, with surrounding whitespace ignored.
class DmnExcelDuplicateAnalysis {
  DmnExcelDuplicateAnalysis._({
    required this.duplicates,
    required this.importedRuleCount,
  });

  factory DmnExcelDuplicateAnalysis.analyze({
    required DmnDecisionTable existingTable,
    required List<DmnRule> importedRules,
  }) {
    final existingByKey = <String, List<String>>{};
    for (final rule in existingTable.rules) {
      existingByKey.putIfAbsent(_ruleKey(rule), () => []).add(rule.id);
    }

    final firstImportedIndexByKey = <String, int>{};
    final duplicates = <DmnExcelRuleDuplicate>[];
    for (var index = 0; index < importedRules.length; index++) {
      final key = _ruleKey(importedRules[index]);
      final existingIds = existingByKey[key] ?? const <String>[];
      final earlierIndex = firstImportedIndexByKey[key];
      if (existingIds.isNotEmpty || earlierIndex != null) {
        duplicates.add(DmnExcelRuleDuplicate(
          importedIndex: index,
          existingRuleIds: existingIds,
          earlierImportedIndexes: earlierIndex == null ? const [] : [earlierIndex],
        ));
      } else {
        firstImportedIndexByKey[key] = index;
      }
    }

    return DmnExcelDuplicateAnalysis._(
      duplicates: List.unmodifiable(duplicates),
      importedRuleCount: importedRules.length,
    );
  }

  final List<DmnExcelRuleDuplicate> duplicates;
  final int importedRuleCount;

  int get duplicateCount => duplicates.length;

  /// Returns imported rules in workbook order. By default, existing matches
  /// and later repetitions in the workbook are skipped. Opting in includes
  /// every imported row without modifying or replacing existing rules.
  List<DmnRule> rulesToAppend(
    List<DmnRule> importedRules, {
    bool includeDuplicates = false,
  }) {
    if (includeDuplicates) return List.unmodifiable(importedRules);
    final skippedIndexes = duplicates.map((item) => item.importedIndex).toSet();
    return List.unmodifiable([
      for (var index = 0; index < importedRules.length; index++)
        if (!skippedIndexes.contains(index)) importedRules[index],
    ]);
  }

  int skippedCount({
    bool includeDuplicates = false,
  }) => includeDuplicates ? 0 : duplicateCount;
}

/// The user's explicit decision from the import preview.
class DmnExcelImportSelection {
  const DmnExcelImportSelection({
    required this.rules,
    required this.skippedDuplicateCount,
  });

  final List<DmnRule> rules;
  final int skippedDuplicateCount;
}

String _ruleKey(DmnRule rule) => jsonEncode([
  for (final entry in rule.inputEntries) entry.trim(),
  const <String>['--outputs--'],
  for (final entry in rule.outputEntries) entry.trim(),
]);
