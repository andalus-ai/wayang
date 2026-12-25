import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn/dmn_excel_validation_analysis.dart';
import 'package:wy_schema/wy_schema.dart';

void main() {
  const importedRules = [
    DmnRule(id: 'imported-1', inputEntries: ['< 18'], outputEntries: ['"minor"']),
    DmnRule(id: 'imported-2', inputEntries: ['>= 18'], outputEntries: ['"adult"']),
  ];

  test('associates findings with imported rows by element ID', () {
    const report = ValidationReport(
      valid: false,
      items: [
        ValidationItem(
          severity: 'ERROR',
          message: 'Invalid FEEL expression',
          elementId: 'imported-1',
        ),
        ValidationItem(
          severity: 'WARNING',
          message: 'Rule is unreachable',
          elementId: 'imported-2',
        ),
      ],
    );

    final analysis = DmnExcelValidationAnalysis.analyze(
      importedRules: importedRules,
      report: report,
    );

    expect(analysis.byImportedIndex[0]?.errors, hasLength(1));
    expect(analysis.byImportedIndex[0]?.warnings, isEmpty);
    expect(analysis.byImportedIndex[1]?.errors, isEmpty);
    expect(analysis.byImportedIndex[1]?.warnings, hasLength(1));
    expect(analysis.globalItems, isEmpty);
    expect(analysis.rowErrorCount, 1);
    expect(analysis.rowWarningCount, 1);
    expect(analysis.errorCount, 1);
    expect(analysis.warningCount, 1);
    expect(analysis.hasErrors, isTrue);
  });

  test('edited rules retain row identity for revalidation findings', () {
    final editedRule = importedRules.first
        .withInputEntry(0, '>= 21')
        .withOutputEntry(0, '"adult"')
        .copyWith(annotation: 'corrected row');

    final analysis = DmnExcelValidationAnalysis.analyze(
      importedRules: [editedRule, importedRules.last],
      report: const ValidationReport(
        valid: false,
        items: [
          ValidationItem(
            severity: 'ERROR',
            message: 'Edited expression is invalid',
            elementId: 'imported-1',
          ),
        ],
      ),
    );

    expect(editedRule.id, 'imported-1');
    expect(analysis.byImportedIndex[0]?.errors.single.message,
        'Edited expression is invalid');
    expect(analysis.globalItems, isEmpty);
  });

  test('keeps unassociated findings at table level', () {
    const report = ValidationReport(
      valid: false,
      items: [
        ValidationItem(
          severity: 'ERROR',
          message: 'Table-level validation failure',
        ),
        ValidationItem(
          severity: 'WARNING',
          message: 'Finding for an existing rule',
          elementId: 'existing-rule',
        ),
      ],
    );

    final analysis = DmnExcelValidationAnalysis.analyze(
      importedRules: importedRules,
      report: report,
    );

    expect(analysis.byImportedIndex, isEmpty);
    expect(analysis.globalItems, hasLength(2));
    expect(analysis.rowErrorCount, 0);
    expect(analysis.rowWarningCount, 0);
    expect(analysis.errorCount, 1);
    expect(analysis.warningCount, 1);
  });
}
