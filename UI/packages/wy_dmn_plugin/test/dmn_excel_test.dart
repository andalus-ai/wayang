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
    // A small workbook is generated with the same explicit text-cell API used
    // by the exporter, so this also exercises header mapping independently.
    final workbook = Excel.createExcel();
    final sheet = workbook[workbook.getDefaultSheet() ?? 'Sheet1'];
    sheet.appendRow([
      const TextCellValue('Tier'),
      const TextCellValue('Extra'),
    ]);
    sheet.appendRow([
      const TextCellValue('"gold"'),
      const TextCellValue('ignored'),
    ]);
    final result = rulesFromExcel(
      Uint8List.fromList(workbook.encode()!),
      _table(),
      _newId,
    );

    expect(result.error, isNull);
    expect(result.rules.single.inputEntries, ['-', '-']);
    expect(result.rules.single.outputEntries, ['"gold"']);
    expect(result.ignoredColumns, ['Extra']);
  });
}
