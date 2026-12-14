import 'dart:typed_data';

import 'package:excel/excel.dart';

import '../dmn.dart';
import 'dmn_csv.dart' show csvMaxRows;

/// Resource limits applied before importing a workbook into the editor.
const int dmnExcelMaxBytes = 5 * 1024 * 1024;
const int dmnExcelMaxColumns = 100;

/// Result of importing rules from the first non-empty worksheet.
class DmnExcelImport {
  const DmnExcelImport({
    this.rules = const [],
    this.ignoredColumns = const [],
    this.sheetName,
    this.error,
  });

  final List<DmnRule> rules;
  final List<String> ignoredColumns;
  final String? sheetName;
  final String? error;
}

/// Exports a decision table's rule grid to an XLSX workbook.
///
/// Every value is written as an explicit text cell. This preserves FEEL
/// expressions and prevents spreadsheet formula execution for values such as
/// `=SUM(A1:A2)`, `+1`, or `@name`.
Uint8List rulesToExcel(DmnDecisionTable table) {
  final workbook = Excel.createExcel();
  final defaultSheet = workbook.getDefaultSheet();
  final sheet = workbook[defaultSheet ?? 'Rules'];
  sheet.appendRow([
    for (final column in table.inputs) TextCellValue(column.label),
    for (final column in table.outputs) TextCellValue(column.label),
    const TextCellValue('Note'),
  ]);
  for (final rule in table.rules) {
    sheet.appendRow([
      for (var i = 0; i < table.inputs.length; i++)
        TextCellValue(i < rule.inputEntries.length ? rule.inputEntries[i] : '-'),
      for (var i = 0; i < table.outputs.length; i++)
        TextCellValue(i < rule.outputEntries.length ? rule.outputEntries[i] : ''),
      TextCellValue(rule.annotation),
    ]);
  }
  final bytes = workbook.encode();
  if (bytes == null) {
    throw StateError('The decision table could not be encoded as XLSX.');
  }
  return Uint8List.fromList(bytes);
}

/// Imports decision rules from the first non-empty worksheet in [bytes].
///
/// Headers are matched to input/output labels case-insensitively, independent
/// of order. An optional `Note` column maps to rule annotations. Unknown
/// columns are reported; missing input/output columns receive the same
/// defaults as CSV import. The caller controls IDs and when imported rules
/// are applied, allowing the UI to preview and validate before mutation.
DmnExcelImport rulesFromExcel(
  Uint8List bytes,
  DmnDecisionTable table,
  String Function() newId,
) {
  if (bytes.isEmpty || bytes.length > dmnExcelMaxBytes) {
    return const DmnExcelImport(
      error: 'The workbook is empty or exceeds the 5 MB import limit.',
    );
  }

  try {
    final workbook = Excel.decodeBytes(bytes);
    Sheet? selected;
    String? selectedName;
    for (final name in workbook.tables.keys) {
      final candidate = workbook.tables[name];
      if (candidate == null || candidate.rows.isEmpty) continue;
      if (candidate.rows.every((row) => row.every((cell) => cell?.value == null))) {
        continue;
      }
      selected = candidate;
      selectedName = name;
      break;
    }
    if (selected == null) {
      return const DmnExcelImport(error: 'The workbook has no non-empty worksheet.');
    }

    final rows = selected.rows;
    final header = rows.first.map(_cellText).toList(growable: false);
    if (header.isEmpty || header.length > dmnExcelMaxColumns) {
      return const DmnExcelImport(error: 'The worksheet has an invalid number of columns.');
    }
    if (rows.length < 2) {
      return DmnExcelImport(
        sheetName: selectedName,
        error: 'Need a header row and at least one rule row.',
      );
    }

    final normalized = header.map((value) => value.trim().toLowerCase()).toList();
    int? find(String label) {
      final index = normalized.indexOf(label.trim().toLowerCase());
      return index < 0 ? null : index;
    }

    final inputColumns = [for (final column in table.inputs) find(column.label)];
    final outputColumns = [for (final column in table.outputs) find(column.label)];
    final noteColumn = find('note');
    if (inputColumns.every((index) => index == null) &&
        outputColumns.every((index) => index == null)) {
      return DmnExcelImport(
        sheetName: selectedName,
        error: 'No worksheet header matches a decision-table column label.',
      );
    }

    final used = <int>{
      ...inputColumns.whereType<int>(),
      ...outputColumns.whereType<int>(),
      if (noteColumn != null) noteColumn,
    };
    final ignored = [
      for (var i = 0; i < header.length; i++)
        if (!used.contains(i) && header[i].trim().isNotEmpty) header[i].trim(),
    ];

    String valueAt(List<Data?> row, int? index, String fallback) {
      if (index == null || index >= row.length) return fallback;
      return _cellText(row[index]);
    }

    final rules = <DmnRule>[];
    for (final row in rows.skip(1)) {
      if (rules.length >= csvMaxRows) break;
      if (row.every((cell) => _cellText(cell).trim().isEmpty)) continue;
      rules.add(DmnRule(
        id: newId(),
        inputEntries: [
          for (final index in inputColumns)
            _defaultInput(valueAt(row, index, '-')),
        ],
        outputEntries: [
          for (final index in outputColumns) valueAt(row, index, ''),
        ],
        annotation: valueAt(row, noteColumn, ''),
      ));
    }
    if (rules.isEmpty) {
      return DmnExcelImport(
        sheetName: selectedName,
        error: 'The worksheet contains no rule rows.',
      );
    }
    return DmnExcelImport(
      rules: rules,
      ignoredColumns: ignored,
      sheetName: selectedName,
    );
  } on FormatException catch (error) {
    return DmnExcelImport(error: error.message);
  } catch (_) {
    return const DmnExcelImport(
      error: 'The workbook could not be read. Use a valid .xlsx file.',
    );
  }
}

String _cellText(Data? cell) {
  switch (cell?.value) {
    case null:
      return '';
    case TextCellValue value:
      return value.value.toString();
    case IntCellValue value:
      return value.value.toString();
    case DoubleCellValue value:
      return value.value.toString();
    case BoolCellValue value:
      return value.value.toString();
    case DateCellValue value:
      return value.asDateTimeLocal().toIso8601String().split('T').first;
    case DateTimeCellValue value:
      return value.asDateTimeLocal().toIso8601String();
    case TimeCellValue value:
      return value.asDuration().toString();
    case FormulaCellValue():
      throw const FormatException(
        'Formula cells are not imported. Convert them to values or plain text first.',
      );
  }
}

String _defaultInput(String value) => value.trim().isEmpty ? '-' : value;
