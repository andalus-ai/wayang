import 'package:material_ui/material_ui.dart';

import '../dmn.dart';
import '../dmn/dmn_excel.dart';

/// Collects worksheet and source-column choices before a workbook is parsed.
class DmnExcelImportMappingDialog extends StatefulWidget {
  const DmnExcelImportMappingDialog({
    super.key,
    required this.table,
    required this.inspection,
  });

  final DmnDecisionTable table;
  final DmnExcelWorkbookInspection inspection;

  @override
  State<DmnExcelImportMappingDialog> createState() =>
      _DmnExcelImportMappingDialogState();
}

class _DmnExcelImportMappingDialogState
    extends State<DmnExcelImportMappingDialog> {
  late String _worksheetName;
  late Map<String, int?> _columnIndexes;
  int? _noteColumnIndex;

  DmnExcelWorksheet get _worksheet => widget.inspection.worksheets
      .firstWhere((worksheet) => worksheet.name == _worksheetName);

  List<(String, String)> get _columns => [
        for (final column in widget.table.inputs)
          (column.id, 'Input · ${column.label}'),
        for (final column in widget.table.outputs)
          (column.id, 'Output · ${column.label}'),
      ];

  @override
  void initState() {
    super.initState();
    _worksheetName = widget.inspection.worksheets.first.name;
    _resetAutomaticMapping();
  }

  void _resetAutomaticMapping() {
    final headers = _worksheet.headers;
    int? find(String label) {
      final normalized = label.trim().toLowerCase();
      final matches = [
        for (var i = 0; i < headers.length; i++)
          if (headers[i].trim().toLowerCase() == normalized) i,
      ];
      return matches.length == 1 ? matches.single : null;
    }

    _columnIndexes = {
      for (final column in widget.table.inputs)
        column.id: find(column.label),
      for (final column in widget.table.outputs)
        column.id: find(column.label),
    };
    _noteColumnIndex = find('Note');
  }

  List<DropdownMenuItem<int?>> _sourceItems(String columnId) {
    final selectedElsewhere = {
      for (final entry in _columnIndexes.entries)
        if (entry.key != columnId && entry.value != null) entry.value!,
      if (_noteColumnIndex != null) _noteColumnIndex!,
    };
    final current = _columnIndexes[columnId];
    return [
      const DropdownMenuItem<int?>(
        value: null,
        child: Text('Not mapped · use default'),
      ),
      for (var index = 0; index < _worksheet.headers.length; index++)
        if (!selectedElsewhere.contains(index) || current == index)
          DropdownMenuItem<int?>(
            value: index,
            child: Text(
              '${_worksheet.headers[index].isEmpty ? '(blank header)' : _worksheet.headers[index]} · column ${index + 1}',
              overflow: TextOverflow.ellipsis,
            ),
          ),
    ];
  }

  List<DropdownMenuItem<int?>> get _noteItems {
    final selectedElsewhere = _columnIndexes.values.whereType<int>().toSet();
    return [
      const DropdownMenuItem<int?>(
        value: null,
        child: Text('No note column'),
      ),
      for (var index = 0; index < _worksheet.headers.length; index++)
        if (!selectedElsewhere.contains(index) || _noteColumnIndex == index)
          DropdownMenuItem<int?>(
            value: index,
            child: Text(
              '${_worksheet.headers[index].isEmpty ? '(blank header)' : _worksheet.headers[index]} · column ${index + 1}',
              overflow: TextOverflow.ellipsis,
            ),
          ),
    ];
  }

  void _changeColumn(String id, int? index) {
    setState(() {
      _columnIndexes[id] = index;
      if (index != null && _noteColumnIndex == index) {
        _noteColumnIndex = null;
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Configure Excel import'),
      content: SizedBox(
        width: 620,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text(
                'Choose the worksheet and match its columns to this decision table. Matching headers are selected automatically.',
              ),
              const SizedBox(height: 16),
              DropdownButtonFormField<String>(
                key: const ValueKey('dmn-excel-worksheet'),
                value: _worksheetName,
                decoration: const InputDecoration(
                  labelText: 'Worksheet',
                  border: OutlineInputBorder(),
                ),
                items: [
                  for (final worksheet in widget.inspection.worksheets)
                    DropdownMenuItem(
                      value: worksheet.name,
                      child: Text(
                        '${worksheet.name} · ${worksheet.rowCount} rows',
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                ],
                onChanged: (name) {
                  if (name == null) return;
                  setState(() {
                    _worksheetName = name;
                    _resetAutomaticMapping();
                  });
                },
              ),
              const SizedBox(height: 20),
              Text('Decision table columns',
                  style: Theme.of(context).textTheme.titleSmall),
              const SizedBox(height: 8),
              for (final column in _columns)
                Padding(
                  padding: const EdgeInsets.only(bottom: 10),
                  child: DropdownButtonFormField<int?>(
                    key: ValueKey('dmn-excel-column-${column.$1}'),
                    value: _columnIndexes[column.$1],
                    isExpanded: true,
                    decoration: InputDecoration(
                      labelText: column.$2,
                      border: const OutlineInputBorder(),
                    ),
                    items: _sourceItems(column.$1),
                    onChanged: (index) => _changeColumn(column.$1, index),
                  ),
                ),
              DropdownButtonFormField<int?>(
                key: const ValueKey('dmn-excel-note-column'),
                value: _noteColumnIndex,
                isExpanded: true,
                decoration: const InputDecoration(
                  labelText: 'Rule annotation',
                  border: OutlineInputBorder(),
                ),
                items: _noteItems,
                onChanged: (index) => setState(() {
                  _noteColumnIndex = index;
                  if (index != null) {
                    _columnIndexes.updateAll(
                      (_, value) => value == index ? null : value,
                    );
                  }
                }),
              ),
              const SizedBox(height: 12),
              Text(
                '${_worksheet.headers.length} source columns · ${_worksheet.rowCount} data rows',
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel'),
        ),
        FilledButton(
          onPressed: () => Navigator.pop(
            context,
            DmnExcelImportOptions(
              worksheetName: _worksheetName,
              columnIndexesById: {
                for (final entry in _columnIndexes.entries)
                  if (entry.value != null) entry.key: entry.value!,
              },
              noteColumnIndex: _noteColumnIndex,
              useExplicitColumnMapping: true,
            ),
          ),
          child: const Text('Preview import'),
        ),
      ],
    );
  }
}

/// Opens the mapping dialog and returns null when the user cancels.
Future<DmnExcelImportOptions?> showDmnExcelImportMappingDialog(
  BuildContext context, {
  required DmnDecisionTable table,
  required DmnExcelWorkbookInspection inspection,
}) {
  if (inspection.worksheets.isEmpty) {
    throw ArgumentError('At least one non-empty worksheet is required.');
  }
  return showDialog<DmnExcelImportOptions>(
    context: context,
    builder: (context) => DmnExcelImportMappingDialog(
      table: table,
      inspection: inspection,
    ),
  );
}
