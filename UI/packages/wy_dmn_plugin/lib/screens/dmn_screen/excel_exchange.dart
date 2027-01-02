part of '../dmn_screen.dart';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_schema/wy_schema.dart';

import '../../dmn.dart';
import '../../dmn/dmn_excel.dart';
import '../../dmn_controller.dart';
import '../../dmn_file_exchange.dart';
import '../../provider/dmn_file_exchange_provider.dart';

Future<void> _exportRulesToXlsx(
  BuildContext context,
  WidgetRef ref,
  DmnDecisionTable table,
) async {
  try {
    final exchange = ref.read(dmnFileExchangePortProvider);
    await exchange.saveXlsx(
      fileName: dmnXlsxFileName(table.name),
      bytes: rulesToExcel(table),
    );
  } catch (error) {
    if (!context.mounted) return;
    await _showXlsxOperationError(
      context,
      'Excel export failed',
      'The decision table could not be exported: $error',
    );
  }
}

Future<void> _importRulesFromXlsx(
  BuildContext context,
  WidgetRef ref,
  String tableId,
) async {
  DmnXlsxFile? file;
  try {
    file = await ref.read(dmnFileExchangePortProvider).pickXlsx();
  } catch (error) {
    if (!context.mounted) return;
    await _showXlsxOperationError(
      context,
      'Excel import failed',
      'The workbook could not be opened: $error',
    );
    return;
  }
  if (file == null || !context.mounted) return;
  final selectedFile = file;

  final controller = ref.read(dmnControllerProvider(tableId).notifier);
  final table = ref.read(dmnControllerProvider(tableId)).table;
  if (table == null) return;

  final imported = rulesFromExcel(
    selectedFile.bytes,
    table,
    controller.newRuleId,
  );
  if (imported.error != null) {
    await _showXlsxImportError(context, imported.error!);
    return;
  }

  final candidate = table.copyWith(rules: [...table.rules, ...imported.rules]);
  ValidationReport validation;
  try {
    validation = await controller.validateCandidate(candidate);
  } catch (error) {
    if (!context.mounted) return;
    await _showXlsxImportError(
      context,
      'The imported rules could not be validated: $error',
    );
    return;
  }
  if (!context.mounted) return;

  final confirmed = await showDialog<bool>(
    context: context,
    builder: (dialogContext) => _DmnXlsxImportPreview(
      fileName: selectedFile.name,
      sheetName: imported.sheetName,
      existingCount: table.rules.length,
      rules: imported.rules,
      ignoredColumns: imported.ignoredColumns,
      validation: validation,
    ),
  );
  if (confirmed != true || !context.mounted) return;

  controller.appendRules(imported.rules);
  ScaffoldMessenger.of(context).showSnackBar(
    SnackBar(
      content: Text(
        'Imported ${imported.rules.length} rules from ${selectedFile.name}.',
      ),
    ),
  );
}

Future<void> _showXlsxImportError(BuildContext context, String message) {
  return _showXlsxOperationError(context, 'Excel import failed', message);
}

Future<void> _showXlsxOperationError(
  BuildContext context,
  String title,
  String message,
) {
  return showDialog<void>(
    context: context,
    builder: (dialogContext) => AlertDialog(
      title: Text(title),
      content: SelectableText(message),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(dialogContext),
          child: const Text('Close'),
        ),
      ],
    ),
  );
}

class _DmnXlsxImportPreview extends StatelessWidget {
  const _DmnXlsxImportPreview({
    required this.fileName,
    required this.sheetName,
    required this.existingCount,
    required this.rules,
    required this.ignoredColumns,
    required this.validation,
  });

  final String fileName;
  final String? sheetName;
  final int existingCount;
  final List<DmnRule> rules;
  final List<String> ignoredColumns;
  final ValidationReport validation;

  @override
  Widget build(BuildContext context) {
    final errors = validation.items.where((item) => item.isError).toList();
    final warnings = validation.items.where((item) => !item.isError).toList();
    return AlertDialog(
      title: const Text('Review Excel import'),
      content: SizedBox(
        width: 640,
        child: SingleChildScrollView(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(fileName, style: Theme.of(context).textTheme.titleSmall),
              if (sheetName != null) Text('Worksheet: $sheetName'),
              const SizedBox(height: 12),
              Text(
                '${rules.length} rules will be appended to $existingCount existing rules.',
              ),
              if (ignoredColumns.isNotEmpty) ...[
                const SizedBox(height: 8),
                Text('Ignored columns: ${ignoredColumns.join(', ')}'),
              ],
              const SizedBox(height: 12),
              Text('Preview', style: Theme.of(context).textTheme.titleSmall),
              for (final rule in rules.take(8))
                ListTile(
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: Text(
                    [...rule.inputEntries, ...rule.outputEntries].join('  →  '),
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                  ),
                  subtitle: rule.annotation.isEmpty
                      ? null
                      : Text(rule.annotation),
                ),
              if (rules.length > 8) Text('And ${rules.length - 8} more rules…'),
              const Divider(),
              Row(
                children: [
                  Icon(
                    errors.isEmpty
                        ? Icons.check_circle_outline
                        : Icons.error_outline,
                    color: errors.isEmpty
                        ? Theme.of(context).colorScheme.primary
                        : Theme.of(context).colorScheme.error,
                    size: 18,
                  ),
                  const SizedBox(width: 8),
                  Text(
                    errors.isEmpty
                        ? 'Validation passed'
                        : '${errors.length} validation errors',
                  ),
                ],
              ),
              for (final item in [...errors, ...warnings])
                Padding(
                  padding: const EdgeInsets.only(top: 6),
                  child: Text(
                    '${item.severity}: ${item.message}',
                    style: TextStyle(
                      color: item.isError
                          ? Theme.of(context).colorScheme.error
                          : Theme.of(context).colorScheme.onSurfaceVariant,
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context, false),
          child: const Text('Cancel'),
        ),
        FilledButton(
          onPressed: validation.valid
              ? () => Navigator.pop(context, true)
              : null,
          child: Text('Append ${rules.length} rules'),
        ),
      ],
    );
  }
}
