part of '../dmn_screen.dart';

/// Review of parsed workbook rules. It never mutates the editor itself.
class _DmnExcelImportPreview extends StatelessWidget {
  const _DmnExcelImportPreview({
    required this.result,
    required this.existingRuleCount,
    this.validation,
  });

  final DmnExcelImport result;
  final int existingRuleCount;
  final ValidationReport? validation;

  @override
  Widget build(BuildContext context) {
    final hasValidationErrors = validation?.items.any((item) => item.isError) ?? false;
    final canApply = result.error == null && result.rules.isNotEmpty && !hasValidationErrors;
    final previewRules = result.rules.take(8).toList(growable: false);

    return AlertDialog(
      title: const Text('Preview Excel import'),
      content: SizedBox(
        width: 760,
        child: SingleChildScrollView(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: [
              if (result.sheetName != null)
                Text('Worksheet: ${result.sheetName}'),
              const SizedBox(height: 8),
              if (result.error != null)
                Text(
                  result.error!,
                  style: const TextStyle(color: AppColors.danger),
                )
              else ...[
                Text(
                  '${result.rules.length} rules found. They will be appended after the ${existingRuleCount} existing rules.',
                ),
                if (validation != null && validation!.items.isNotEmpty) ...[
                  const SizedBox(height: 8),
                  const Text('Validation'),
                  for (final item in validation!.items)
                    Padding(
                      padding: const EdgeInsets.only(top: 4),
                      child: Text(
                        '${item.isError ? 'Error' : 'Warning'}: ${item.message}',
                        style: TextStyle(
                          color: item.isError ? AppColors.danger : AppColors.warning,
                        ),
                      ),
                    ),
                ],
                if (hasValidationErrors)
                  const Padding(
                    padding: EdgeInsets.only(top: 8),
                    child: Text(
                      'Resolve validation errors before importing these rules.',
                      style: TextStyle(color: AppColors.danger),
                    ),
                  ),
                if (result.ignoredColumns.isNotEmpty) ...[
                  const SizedBox(height: 8),
                  Text(
                    'Ignored columns: ${result.ignoredColumns.join(', ')}',
                    style: const TextStyle(color: AppColors.warning),
                  ),
                ],
                const SizedBox(height: 12),
                SingleChildScrollView(
                  scrollDirection: Axis.horizontal,
                  child: DataTable(
                    columns: [
                      const DataColumn(label: Text('#')),
                      for (var i = 0; i < result.rules.first.inputEntries.length; i++)
                        DataColumn(label: Text('Input ${i + 1}')),
                      for (var i = 0; i < result.rules.first.outputEntries.length; i++)
                        DataColumn(label: Text('Output ${i + 1}')),
                      const DataColumn(label: Text('Note')),
                    ],
                    rows: [
                      for (var index = 0; index < previewRules.length; index++)
                        DataRow(cells: [
                          DataCell(Text('${index + 1}')),
                          for (final value in previewRules[index].inputEntries)
                            DataCell(ConstrainedBox(
                              constraints: const BoxConstraints(maxWidth: 150),
                              child: Text(value, overflow: TextOverflow.ellipsis),
                            )),
                          for (final value in previewRules[index].outputEntries)
                            DataCell(ConstrainedBox(
                              constraints: const BoxConstraints(maxWidth: 150),
                              child: Text(value, overflow: TextOverflow.ellipsis),
                            )),
                          DataCell(ConstrainedBox(
                            constraints: const BoxConstraints(maxWidth: 180),
                            child: Text(
                              previewRules[index].annotation,
                              overflow: TextOverflow.ellipsis,
                            ),
                          )),
                        ]),
                    ],
                  ),
                ),
                if (result.rules.length > previewRules.length)
                  Padding(
                    padding: const EdgeInsets.only(top: 8),
                    child: Text('Showing first ${previewRules.length} of ${result.rules.length} rules.'),
                  ),
              ],
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context, false),
          child: const Text('Cancel'),
        ),
        FilledButton.icon(
          onPressed: canApply ? () => Navigator.pop(context, true) : null,
          icon: const Icon(Icons.playlist_add),
          label: const Text('Append rules'),
        ),
      ],
    );
  }
}
