import 'dart:typed_data';

import 'package:excel/excel.dart';

import '../dmn.dart';
import 'dmn_csv.dart' show csvMaxRows;

/// Resource limits applied before importing a workbook into the editor.
const int dmnExcelMaxBytes = 5 * 1024 * 1024;
const int dmnExcelMaxColumns = 100;

/// Header and row metadata for one non-empty worksheet.
class DmnExcelWorksheet {
  const DmnExcelWorksheet({
    required this.name,
    required this.headers,
    required this.rowCount,
  });

  final String name;
  final List<String> headers;
  final int rowCount;
}

/// Safe, read-only workbook metadata used to build an import mapping UI.
class DmnExcelWorkbookInspection {
  const DmnExcelWorkbookInspection({
    this.worksheets = const [],
    this.error,
  });

  final List<DmnExcelWorksheet> worksheets;
  final String? error;
}

/// Optional worksheet and source-column choices for an import.
///
/// [columnIndexesById] maps a DMN input/output column ID to a zero-based
/// worksheet column index. When empty, headers are matched automatically.
/// [noteColumnIndex] is only used with an explicit mapping.
class DmnExcelImportOptions {
  const DmnExcelImportOptions({
    this.worksheetName,
    this.columnIndexesById = const {},
    this.noteColumnIndex,
    this.useExplicitColumnMapping = false,
  });

  final String? worksheetName;
  final Map<String, int> columnIndexesById;
  final int? noteColumnIndex;

  /// Forces the supplied mapping to be used even when no columns are mapped.
  /// Unmapped DMN columns then receive the codec's normal default values.
  final bool useExplicitColumnMapping;
}

/// Result of importing decision rules from an XLSX worksheet.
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

/// Inspects worksheet names, headers, and row counts without creating rules.
DmnExcelWorkbookInspection inspectExcelWorkbook(Uint8List bytes) {
  if (bytes.isEmpty || bytes.length > dmnExcelMaxBytes) {
    return const DmnExcelWorkbookInspection(
      error: 'The workbook is empty or exceeds the 5 MB import limit.',
    );
  }

  try {
    final workbook = Excel.decodeBytes(bytes);
    final worksheets = <DmnExcelWorksheet>[];
    for (final name in workbook.tables.keys) {
      final sheet = workbook.tables[name];
      if (sheet == null || _isEmptySheet(sheet)) continue;
      if (sheet.rows.first.length > dmnExcelMaxColumns) {
        return DmnExcelWorkbookInspection(
          error: 'Worksheet "$name" has more than $dmnExcelMaxColumns columns.',
        );
      }
      worksheets.add(DmnExcelWorksheet(
        name: name,
        headers: sheet.rows.first.map(_cellText).toList(growable: false),
        rowCount: sheet.rows.length - 1,
      ));
    }
    if (worksheets.isEmpty) {
      return const DmnExcelWorkbookInspection(
        error: 'The workbook has no non-empty worksheet.',
      );
    }
    return DmnExcelWorkbookInspection(worksheets: worksheets);
  } on FormatException catch (error) {
    return DmnExcelWorkbookInspection(error: error.message);
  } catch (_) {
    return const DmnExcelWorkbookInspection(
      error: 'The workbook could not be read. Use a valid .xlsx file.',
    );
  }
}

/// Imports decision rules from an XLSX worksheet in [bytes].
///
/// By default the first non-empty worksheet is selected and headers are
/// matched to input/output labels case-insensitively. Supply [options] to
/// select a worksheet and/or explicitly map DMN column IDs to worksheet
/// column indexes. The caller controls IDs and when imported rules are
/// applied, allowing the UI to preview and validate before mutation.
DmnExcelImport rulesFromExcel(
  Uint8List bytes,
  DmnDecisionTable table,
  String Function() newId, {
  DmnExcelImportOptions? options,
}) {
  if (bytes.isEmpty || bytes.length > dmnExcelMaxBytes) {
    return const DmnExcelImport(
      error: 'The workbook is empty or exceeds the 5 MB import limit.',
    );
  }

  try {
    final workbook = Excel.decodeBytes(bytes);
    Sheet? selected;
    String? selectedName;
    final requestedName = options?.worksheetName;
    if (requestedName != null) {
      selected = workbook.tables[requestedName];
      if (selected == null || _isEmptySheet(selected)) {
        return DmnExcelImport(
          sheetName: requestedName,
          error: 'Worksheet "$requestedName" is missing or empty.',
        );
      }
      selectedName = requestedName;
    } else {
      for (final name in workbook.tables.keys) {
        final candidate = workbook.tables[name];
        if (candidate == null || _isEmptySheet(candidate)) continue;
        selected = candidate;
        selectedName = name;
        break;
      }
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

    final explicit = options != null &&
        (options.useExplicitColumnMapping || options.columnIndexesById.isNotEmpty);
    final inputColumns = <int?>[];
    final outputColumns = <int?>[];
    int? noteColumn;

    if (explicit) {
      final knownIds = {
        ...table.inputs.map((column) => column.id),
        ...table.outputs.map((column) => column.id),
      };
      if (options.columnIndexesById.keys.any((id) => !knownIds.contains(id))) {
        return DmnExcelImport(
          sheetName: selectedName,
          error: 'The import mapping contains an unknown decision-table column.',
        );
      }
      final indexes = [
        ...options.columnIndexesById.values,
        if (options.noteColumnIndex != null) options.noteColumnIndex!,
      ];
      if (indexes.any((index) => index < 0 || index >= header.length) ||
          indexes.toSet().length != indexes.length) {
        return DmnExcelImport(
          sheetName: selectedName,
          error: 'Each mapped worksheet column must be valid and used only once.',
        );
      }
      inputColumns.addAll([
        for (final column in table.inputs)
          options.columnIndexesById[column.id],
      ]);
      outputColumns.addAll([
        for (final column in table.outputs)
          options.columnIndexesById[column.id],
      ]);
      noteColumn = options.noteColumnIndex;
    } else {
      final normalized = header.map((value) => value.trim().toLowerCase()).toList();
      int? find(String label) {
        final matches = [
          for (var i = 0; i < normalized.length; i++)
            if (normalized[i] == label.trim().toLowerCase()) i,
        ];
        if (matches.length > 1) {
          throw FormatException('The worksheet contains duplicate "$label" headers. Choose columns manually.');
        }
        return matches.isEmpty ? null : matches.single;
      }

      inputColumns.addAll([for (final column in table.inputs) find(column.label)]);
      outputColumns.addAll([for (final column in table.outputs) find(column.label)]);
      noteColumn = find('note');
      if (inputColumns.every((index) => index == null) &&
          outputColumns.every((index) => index == null)) {
        return DmnExcelImport(
          sheetName: selectedName,
          error: 'No worksheet header matches a decision-table column label.',
        );
      }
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

bool _isEmptySheet(Sheet sheet) =>
    sheet.rows.isEmpty ||
    sheet.rows.every((row) => row.every((cell) => cell?.value == null));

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
