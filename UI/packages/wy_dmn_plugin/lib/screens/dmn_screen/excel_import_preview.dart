part of '../dmn_screen.dart';

/// Review of parsed workbook rules. It never mutates the editor itself.
class _DmnExcelImportPreview extends StatefulWidget {
  const _DmnExcelImportPreview({
    required this.result,
    required this.existingRuleCount,
    this.validation,
    this.duplicateAnalysis,
  });

  final DmnExcelImport result;
  final int existingRuleCount;
  final ValidationReport? validation;
  final DmnExcelDuplicateAnalysis? duplicateAnalysis;

  @override
  State<_DmnExcelImportPreview> createState() => _DmnExcelImportPreviewState();
}

String _duplicateDescription(DmnExcelRuleDuplicate duplicate) {
  final reasons = <String>[];
  if (duplicate.matchesExisting) {
    reasons.add('matches existing rule(s) ${duplicate.existingRuleIds.join(', ')}');
  }
  if (duplicate.repeatsImport) {
    reasons.add(
      'repeats workbook row(s) ${duplicate.earlierImportedIndexes.map((index) => index + 1).join(', ')}',
    );
  }
  return 'Workbook row ${duplicate.importedIndex + 1}: ${reasons.join(' and ')}.';
}

String _duplicateRowStatus(DmnExcelRuleDuplicate duplicate) {
  final reasons = <String>[];
  if (duplicate.matchesExisting) reasons.add('existing match');
  if (duplicate.repeatsImport) {
    reasons.add(
      'repeats row ${duplicate.earlierImportedIndexes.map((index) => index + 1).join(', ')}',
    );
  }
  return reasons.join(' · ');
}

class _DmnExcelImportPreviewState extends State<_DmnExcelImportPreview> {
  bool _includeDuplicates = false;

  @override
  Widget build(BuildContext context) {
    final result = widget.result;
    final duplicateAnalysis = widget.duplicateAnalysis;
    final validationAnalysis = widget.validation == null
        ? null
        : DmnExcelValidationAnalysis.analyze(
            importedRules: result.rules,
            report: widget.validation!,
          );
    final hasValidationErrors = validationAnalysis?.hasErrors ?? false;
    final acceptedRules = duplicateAnalysis?.rulesToAppend(
          result.rules,
          includeDuplicates: _includeDuplicates,
        ) ??
        result.rules;
    final canApply =
        result.error == null && acceptedRules.isNotEmpty && !hasValidationErrors;
    final previewRules = result.rules.take(8).toList(growable: false);
    final firstRule = result.rules.isEmpty ? null : result.rules.first;
    final duplicateByImportedIndex = {
      for (final duplicate in duplicateAnalysis?.duplicates ??
          const <DmnExcelRuleDuplicate>[])
        duplicate.importedIndex: duplicate,
    };

    return AlertDialog(
      title: const Text('Preview Excel import'),
      content: SizedBox(
        width: 820,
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
                  '${result.rules.length} rules found. They will be appended after ${widget.existingRuleCount} existing rules.',
                ),
                if (duplicateAnalysis != null &&
                    duplicateAnalysis.duplicateCount > 0) ...[
                  const SizedBox(height: 10),
                  Text(
                    '${duplicateAnalysis.duplicateCount} duplicate rows detected.',
                    style: const TextStyle(
                      color: AppColors.warning,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  const SizedBox(height: 4),
                  const Text(
                    'Duplicates match the same ordered input and output expressions. Notes are ignored.',
                  ),
                  CheckboxListTile(
                    contentPadding: EdgeInsets.zero,
                    dense: true,
                    value: _includeDuplicates,
                    onChanged: (value) => setState(
                      () => _includeDuplicates = value ?? false,
                    ),
                    title: const Text('Include duplicate rows anyway'),
                    subtitle: Text(
                      _includeDuplicates
                          ? 'All ${result.rules.length} workbook rows will be appended.'
                          : '${duplicateAnalysis.skippedCount()} duplicate rows will be skipped by default.',
                    ),
                  ),
                  for (final duplicate
                      in duplicateAnalysis.duplicates.take(6))
                    Padding(
                      padding: const EdgeInsets.only(left: 8, bottom: 3),
                      child: Text(
                        _duplicateDescription(duplicate),
                        style: const TextStyle(
                          fontSize: 11,
                          color: AppColors.textSecondaryDark,
                        ),
                      ),
                    ),
                  if (duplicateAnalysis.duplicates.length > 6)
                    Text(
                      'And ${duplicateAnalysis.duplicates.length - 6} more duplicate rows.',
                      style: const TextStyle(fontSize: 11),
                    ),
                ],
                if (validationAnalysis != null &&
                    (validationAnalysis.globalItems.isNotEmpty ||
                        validationAnalysis.byImportedIndex.isNotEmpty)) ...[
                  const SizedBox(height: 8),
                  const Text('Validation findings'),
                  if (validationAnalysis.byImportedIndex.isNotEmpty)
                    Text(
                      '${validationAnalysis.rowErrorCount} errors and '
                      '${validationAnalysis.rowWarningCount} warnings are associated '
                      'with imported rows. See each row’s Import status.',
                      style: const TextStyle(
                        color: AppColors.textSecondaryDark,
                      ),
                    ),
                  for (final item in validationAnalysis.globalItems)
                    Padding(
                      padding: const EdgeInsets.only(top: 4),
                      child: Text(
                        '${item.isError ? 'Error' : 'Warning'}: ${item.message}',
                        style: TextStyle(
                          color: item.isError
                              ? AppColors.danger
                              : AppColors.warning,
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
                      for (var i = 0;
                          i < (firstRule?.inputEntries.length ?? 0);
                          i++)
                        DataColumn(label: Text('Input ${i + 1}')),
                      for (var i = 0;
                          i < (firstRule?.outputEntries.length ?? 0);
                          i++)
                        DataColumn(label: Text('Output ${i + 1}')),
                      const DataColumn(label: Text('Note')),
                      const DataColumn(label: Text('Import status')),
                    ],
                    rows: [
                      for (var index = 0; index < previewRules.length; index++)
                        DataRow(cells: [
                          DataCell(Text('${index + 1}')),
                          for (final value
                              in previewRules[index].inputEntries)
                            DataCell(ConstrainedBox(
                              constraints:
                                  const BoxConstraints(maxWidth: 150),
                              child: Text(
                                value,
                                overflow: TextOverflow.ellipsis,
                              ),
                            )),
                          for (final value
                              in previewRules[index].outputEntries)
                            DataCell(ConstrainedBox(
                              constraints:
                                  const BoxConstraints(maxWidth: 150),
                              child: Text(
                                value,
                                overflow: TextOverflow.ellipsis,
                              ),
                            )),
                          DataCell(ConstrainedBox(
                            constraints:
                                const BoxConstraints(maxWidth: 180),
                            child: Text(
                              previewRules[index].annotation,
                              overflow: TextOverflow.ellipsis,
                            ),
                          )),
                          DataCell(_buildImportStatus(
                            duplicateByImportedIndex[index],
                            validationAnalysis?.byImportedIndex[index],
                            includeDuplicates: _includeDuplicates,
                          )),
                        ]),
                    ],
                  ),
                ),
                if (result.rules.length > previewRules.length)
                  Padding(
                    padding: const EdgeInsets.only(top: 8),
                    child: Text(
                      'Showing first ${previewRules.length} of ${result.rules.length} rules.',
                    ),
                  ),
              ],
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel'),
        ),
        FilledButton.icon(
          onPressed: canApply
              ? () => Navigator.pop(
                    context,
                    DmnExcelImportSelection(
                      rules: acceptedRules,
                      skippedDuplicateCount:
                          duplicateAnalysis?.skippedCount(
                                includeDuplicates: _includeDuplicates,
                              ) ??
                              0,
                    ),
                  )
              : null,
          icon: const Icon(Icons.playlist_add),
          label: Text('Append ${acceptedRules.length} rules'),
        ),
      ],
    );
  }

  Widget _buildImportStatus(
    DmnExcelRuleDuplicate? duplicate,
    DmnExcelRuleValidation? validation, {
    required bool includeDuplicates,
  }) {
    final skipped = duplicate != null && !includeDuplicates;
    final validationErrors = validation?.errors ?? const <ValidationItem>[];
    final validationWarnings =
        validation?.warnings ?? const <ValidationItem>[];
    final labels = <String>[];
    if (validationErrors.isNotEmpty) {
      labels.add('Error · ${validationErrors.length}');
    } else if (validationWarnings.isNotEmpty) {
      labels.add('Warning · ${validationWarnings.length}');
    }
    if (duplicate != null) {
      labels.add(
        skipped
            ? 'Skip · ${_duplicateRowStatus(duplicate)}'
            : 'Include · ${_duplicateRowStatus(duplicate)}',
      );
    }
    if (labels.isEmpty) {
      return const Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(Icons.check_circle_outline, size: 16, color: AppColors.textSecondaryDark),
          SizedBox(width: 5),
          Text('Append'),
        ],
      );
    }

    final color = validationErrors.isNotEmpty
        ? AppColors.danger
        : skipped || validationWarnings.isNotEmpty
            ? AppColors.warning
            : AppColors.textSecondaryDark;
    final tooltipLines = <String>[
      if (validation != null)
        for (final item in validation.items)
          '${item.isError ? 'Error' : 'Warning'}: ${item.message}',
      if (duplicate != null) _duplicateDescription(duplicate),
    ];
    return Tooltip(
      message: tooltipLines.join('\\n'),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(
            validationErrors.isNotEmpty
                ? Icons.error_outline
                : skipped || validationWarnings.isNotEmpty
                    ? Icons.warning_amber_rounded
                    : Icons.info_outline,
            size: 16,
            color: color,
          ),
          const SizedBox(width: 5),
          ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 210),
            child: Text(
              labels.join(' · '),
              overflow: TextOverflow.ellipsis,
              maxLines: 2,
              style: TextStyle(color: color, fontSize: 12),
            ),
          ),
        ],
      ),
    );
  }
}
