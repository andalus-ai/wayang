import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn/dmn_excel_duplicate_analysis.dart';

void main() {
  const table = DmnDecisionTable(
    id: 'decision',
    inputs: [DmnColumn(id: 'age', label: 'Age')],
    outputs: [DmnColumn(id: 'tier', label: 'Tier')],
    rules: [
      DmnRule(
        id: 'existing-a',
        inputEntries: ['>= 18'],
        outputEntries: ['"adult"'],
        annotation: 'existing note',
      ),
      DmnRule(
        id: 'existing-b',
        inputEntries: ['< 18'],
        outputEntries: ['"minor"'],
      ),
    ],
  );

  const imported = [
    DmnRule(id: 'new-a', inputEntries: [' >= 18 '], outputEntries: ['"adult"']),
    DmnRule(id: 'new-b', inputEntries: ['>= 18'], outputEntries: ['"adult"']),
    DmnRule(id: 'new-c', inputEntries: ['< 18'], outputEntries: ['"minor"']),
    DmnRule(id: 'new-d', inputEntries: ['>= 65'], outputEntries: ['"senior"']),
    DmnRule(
      id: 'new-e',
      inputEntries: ['>= 65'],
      outputEntries: ['"senior"'],
      annotation: 'different annotation does not change rule identity',
    ),
  ];

  test('detects existing and within-workbook duplicates by expressions', () {
    final analysis = DmnExcelDuplicateAnalysis.analyze(
      existingTable: table,
      importedRules: imported,
    );

    expect(analysis.duplicateCount, 4);
    expect(analysis.duplicates[0].importedIndex, 0);
    expect(analysis.duplicates[0].existingRuleIds, ['existing-a']);
    expect(analysis.duplicates[1].existingRuleIds, ['existing-a']);
    expect(analysis.duplicates[1].earlierImportedIndexes, [0]);
    expect(analysis.duplicates[2].existingRuleIds, ['existing-b']);
    expect(analysis.duplicates[3].earlierImportedIndexes, [3]);
  });

  test('default policy keeps first new rule and skips all duplicates', () {
    final analysis = DmnExcelDuplicateAnalysis.analyze(
      existingTable: table,
      importedRules: imported,
    );

    final accepted = analysis.rulesToAppend(imported);

    expect(accepted.map((rule) => rule.id), ['new-d']);
    expect(analysis.skippedCount(), 4);
  });

  test('explicit include policy preserves every imported row', () {
    final analysis = DmnExcelDuplicateAnalysis.analyze(
      existingTable: table,
      importedRules: imported,
    );

    expect(
      analysis.rulesToAppend(imported, includeDuplicates: true),
      imported,
    );
    expect(analysis.skippedCount(includeDuplicates: true), 0);
  });

  test('reanalysis after editing a row uses its new expressions', () {
    final edited = const DmnRule(
      id: 'workbook-row',
      inputEntries: ['< 18'],
      outputEntries: ['"minor"'],
      annotation: 'original note',
    )
        .withInputEntry(0, '>= 18')
        .withOutputEntry(0, '"adult"')
        .copyWith(annotation: 'corrected note');

    final analysis = DmnExcelDuplicateAnalysis.analyze(
      existingTable: table,
      importedRules: [edited],
    );

    expect(edited.id, 'workbook-row');
    expect(analysis.duplicateCount, 1);
    expect(analysis.duplicates.single.matchesExisting, isTrue);
    expect(analysis.duplicates.single.existingRuleIds, ['existing-a']);
  });

  test('annotation and generated IDs do not affect duplicate identity', () {
    final analysis = DmnExcelDuplicateAnalysis.analyze(
      existingTable: table,
      importedRules: const [
        DmnRule(
          id: 'different-id',
          inputEntries: ['>= 18'],
          outputEntries: ['"adult"'],
          annotation: 'new annotation',
        ),
      ],
    );

    expect(analysis.duplicateCount, 1);
    expect(analysis.duplicates.single.matchesExisting, isTrue);
  });
}
