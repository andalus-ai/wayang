import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:excel/excel.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn/dmn_excel.dart';

DmnDecisionTable _table() => const DmnDecisionTable(
      id: 'decision',
      name: 'Risk',
      inputs: [
        DmnColumn(id: 'age', label: 'Age', expression: 'age', type: DmnType.number),
        DmnColumn(id: 'country', label: 'Country', expression: 'country'),
      ],
      outputs: [DmnColumn(id: 'tier', label: 'Tier')],
      rules: [
        DmnRule(
          id: 'r1',
          inputEntries: ['< 18', '-'],
          outputEntries: ['"minor"'],
          annotation: 'under 18',
        ),
        DmnRule(
          id: 'r2',
          inputEntries: ['>= 18', '"ID","SG"'],
          outputEntries: ['"adult"'],
          annotation: '=HYPERLINK("https://example.invalid")',
        ),
      ],
    );

int _next = 0;
String _newId() => 'imported-${_next++}';

Uint8List _workbookBytes(void Function(Excel workbook) build) {
  final workbook = Excel.createExcel();
  build(workbook);
  return Uint8List.fromList(workbook.encode()!);
}

void main() {
  test('XLSX export can be imported back without changing rule expressions', () {
    final table = _table();
    final bytes = rulesToExcel(table);
    final result = rulesFromExcel(bytes, table, _newId);

    expect(result.error, isNull);
    expect(result.rules, hasLength(2));
    expect(result.rules[0].inputEntries, table.rules[0].inputEntries);
    expect(result.rules[0].outputEntries, table.rules[0].outputEntries);
    expect(result.rules[1].annotation, table.rules[1].annotation);
    expect(result.rules[1].id, isNot(table.rules[1].id));
  });

  test('XLSX export stores formula-like values as text', () {
    final table = _table();
    final result = rulesFromExcel(rulesToExcel(table), table, _newId);

    expect(result.rules.last.annotation,
        '=HYPERLINK("https://example.invalid")');
  });

  test('empty, oversized and invalid workbooks are rejected', () {
    expect(rulesFromExcel(Uint8List(0), _table(), _newId).error, isNotNull);
    expect(
      rulesFromExcel(
        Uint8List(dmnExcelMaxBytes + 1),
        _table(),
        _newId,
      ).error,
      isNotNull,
    );
    expect(
      rulesFromExcel(Uint8List.fromList([1, 2, 3]), _table(), _newId).error,
      isNotNull,
    );
  });

  test('unknown headers are reported and missing columns use defaults', () {
    final bytes = _workbookBytes((workbook) {
      final sheet = workbook['Rules'];
      sheet.appendRow([
        const TextCellValue('Tier'),
        const TextCellValue('Extra'),
      ]);
      sheet.appendRow([
        const TextCellValue('"gold"'),
        const TextCellValue('ignored'),
      ]);
    });
    final result = rulesFromExcel(bytes, _table(), _newId);

    expect(result.error, isNull);
    expect(result.rules.single.inputEntries, ['-', '-']);
    expect(result.rules.single.outputEntries, ['"gold"']);
    expect(result.ignoredColumns, ['Extra']);
  });

  test('inspection lists non-empty worksheets and their headers', () {
    final bytes = _workbookBytes((workbook) {
      workbook['Read me'].appendRow([const TextCellValue('Overview')]);
      workbook['Rules'].appendRow([
        const TextCellValue('Age'),
        const TextCellValue('Tier'),
      ]);
      workbook['Rules'].appendRow([
        const TextCellValue('>= 18'),
        const TextCellValue('"adult"'),
      ]);
    });

    final inspection = inspectExcelWorkbook(bytes);

    expect(inspection.error, isNull);
    expect(inspection.worksheets.map((sheet) => sheet.name), ['Read me', 'Rules']);
    expect(inspection.worksheets.last.headers, ['Age', 'Tier']);
    expect(inspection.worksheets.last.rowCount, 1);
  });

  test('import can select a worksheet instead of the first non-empty sheet', () {
    final bytes = _workbookBytes((workbook) {
      workbook['Overview'].appendRow([const TextCellValue('Not a decision table')]);
      workbook['Rules'].appendRow([
        const TextCellValue('Age'),
        const TextCellValue('Country'),
        const TextCellValue('Tier'),
      ]);
      workbook['Rules'].appendRow([
        const TextCellValue('>= 18'),
        const TextCellValue('"ID"'),
        const TextCellValue('"adult"'),
      ]);
    });

    final result = rulesFromExcel(
      bytes,
      _table(),
      _newId,
      options: const DmnExcelImportOptions(worksheetName: 'Rules'),
    );

    expect(result.error, isNull);
    expect(result.sheetName, 'Rules');
    expect(result.rules.single.inputEntries, ['>= 18', '"ID"']);
    expect(result.rules.single.outputEntries, ['"adult"']);
  });

  test('explicit column mapping supports renamed and reordered headers', () {
    final bytes = _workbookBytes((workbook) {
      workbook['Rules'].appendRow([
        const TextCellValue('Market'),
        const TextCellValue('Age band'),
        const TextCellValue('Result'),
        const TextCellValue('Comment'),
      ]);
      workbook['Rules'].appendRow([
        const TextCellValue('"ID"'),
        const TextCellValue('>= 18'),
        const TextCellValue('"adult"'),
        const TextCellValue('mapped note'),
      ]);
    });

    final result = rulesFromExcel(
      bytes,
      _table(),
      _newId,
      options: const DmnExcelImportOptions(
        worksheetName: 'Rules',
        columnIndexesById: {'country': 0, 'age': 1, 'tier': 2},
        noteColumnIndex: 3,
      ),
    );

    expect(result.error, isNull);
    expect(result.rules.single.inputEntries, ['>= 18', '"ID"']);
    expect(result.rules.single.outputEntries, ['"adult"']);
    expect(result.rules.single.annotation, 'mapped note');
  });

  test('invalid explicit mappings are rejected before rules are created', () {
    final bytes = _workbookBytes((workbook) {
      workbook['Rules'].appendRow([
        const TextCellValue('A'),
        const TextCellValue('B'),
      ]);
      workbook['Rules'].appendRow([
        const TextCellValue('x'),
        const TextCellValue('y'),
      ]);
    });

    final result = rulesFromExcel(
      bytes,
      _table(),
      _newId,
      options: const DmnExcelImportOptions(
        worksheetName: 'Rules',
        columnIndexesById: {'age': 0, 'country': 0},
      ),
    );

    expect(result.error, contains('used only once'));
    expect(result.rules, isEmpty);
  });

  test('explicit empty mapping leaves every DMN column at its default', () {
    final bytes = _workbookBytes((workbook) {
      workbook['Rules'].appendRow([
        const TextCellValue('Age'),
        const TextCellValue('Tier'),
      ]);
      workbook['Rules'].appendRow([
        const TextCellValue('>= 18'),
        const TextCellValue('"adult"'),
      ]);
    });

    final result = rulesFromExcel(
      bytes,
      _table(),
      _newId,
      options: const DmnExcelImportOptions(
        worksheetName: 'Rules',
        useExplicitColumnMapping: true,
      ),
    );

    expect(result.error, isNull);
    expect(result.rules.single.inputEntries, ['-', '-']);
    expect(result.rules.single.outputEntries, ['']);
  });

  test('automatic mapping rejects duplicate matching headers', () {
    final bytes = _workbookBytes((workbook) {
      workbook['Rules'].appendRow([
        const TextCellValue('Age'),
        const TextCellValue('Age'),
        const TextCellValue('Tier'),
      ]);
      workbook['Rules'].appendRow([
        const TextCellValue('> 18'),
        const TextCellValue('< 65'),
        const TextCellValue('"adult"'),
      ]);
    });

    final result = rulesFromExcel(bytes, _table(), _newId);

    expect(result.error, contains('duplicate "Age" headers'));
  });
}
