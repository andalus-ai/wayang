import '../dmn_catalog.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wds/wds.dart';
import 'package:wy_core/core/unsaved_edits.dart';
import 'package:wy_core/theme/theme.dart';
import '../dmn.dart';
import '../dmn_evaluation.dart';
import '../dmn/dmn_excel.dart';
import '../dmn/dmn_excel_duplicate_analysis.dart';
import '../dmn/dmn/dmn_excel_validation_analysis.dart';
import 'dmn_excel_import_mapping_dialog.dart';
import '../provider/dmn_excel_file_provider.dart';
import '../provider/dmn_repository_provider.dart';
import 'package:wy_schema/wy_schema.dart';
import '../provider/dmn_provider.dart';
import '../provider/dmn_evaluation_provider.dart';
import '../provider/dmn_file_exchange_provider.dart';

part 'dmn_screen/editor.dart';
part 'dmn_screen/decision_grid.dart';
part 'dmn_screen/test_panel.dart';
part 'dmn_screen/excel_import_preview.dart';


class DmnScreen extends ConsumerWidget {
  const DmnScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final tablesAsync = ref.watch(decisionTablesProvider);
    final activeId = ref.watch(activeDecisionTableIdProvider);

    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          WdsPageHeader(
            eyebrow: 'Business automation',
            title: 'DMN Decision Tables',
            description: 'Model business rules as decision tables. Publish a table, then pick it in a Business rule task of a process.',
            actions: [
              tablesAsync.maybeWhen(
                data: (tables) => Row(
                  children: [
                    DropdownButton<String>(
                      value:
                          activeId ??
                          (tables.isNotEmpty ? tables.first.id : null),
                      underline: const SizedBox.shrink(),
                      dropdownColor: AppColors.darkSurfaceRaised,
                      items: tables
                          .map(
                            (t) => DropdownMenuItem(
                              value: t.id,
                              child: Text(t.name),
                            ),
                          )
                          .toList(),
                      onChanged: (v) async {
                        final current =
                            activeId ??
                            (tables.isNotEmpty ? tables.first.id : null);
                        if (v == null || v == current) return;
                        if (current != null &&
                            ref.read(dmnControllerProvider(current)).dirty) {
                          final name =
                              ref
                                  .read(dmnControllerProvider(current))
                                  .table
                                  ?.name ??
                              'this table';
                          if (!await _confirmDiscardEdits(
                            context,
                            what: 'decision table "$name"',
                            save: () => ref
                                .read(dmnControllerProvider(current).notifier)
                                .save(),
                          ))
                            return;
                        }
                        ref.read(activeDecisionTableIdProvider.notifier).state =
                            v;
                      },
                    ),
                    PopupMenuButton<String>(
                      tooltip: 'Table actions',
                      icon: const Icon(
                        Icons.more_vert_rounded,
                        size: 18,
                        color: AppColors.textMutedDark,
                      ),
                      onSelected: (action) => _handleMenuAction(
                        context,
                        ref,
                        action,
                        tables,
                        activeId ??
                            (tables.isNotEmpty ? tables.first.id : null),
                      ),
                      itemBuilder: (context) => const [
                        PopupMenuItem(
                          value: 'new',
                          child: Text('New decision table'),
                        ),
                        PopupMenuItem(
                          value: 'duplicate',
                          child: Text('Duplicate'),
                        ),
                        PopupMenuItem(value: 'rename', child: Text('Rename')),
                        PopupMenuItem(
                          value: 'import-xlsx',
                          child: Text('Import rules from Excel…'),
                        ),
                        PopupMenuItem(
                          value: 'export-xlsx',
                          child: Text('Export rules to Excel…'),
                        ),
                        PopupMenuItem(
                          value: 'export',
                          child: Text('Export as DMN XML'),
                        ),
                        PopupMenuDivider(),
                        PopupMenuItem(
                          value: 'delete',
                          child: Text(
                            'Delete draft',
                            style: TextStyle(color: AppColors.danger),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
                orElse: () => const SizedBox.shrink(),
              ),
            ],
          ),
          const SizedBox(height: 18),
          Expanded(
            child: tablesAsync.when(
              loading: () => const LoadingView(),
              error: (e, _) => WdsEmptyState(
                icon: Icons.error_outline_rounded,
                title: 'Unable to load decision tables',
                description: '$e',
              ),
              data: (tables) {
                if (tables.isEmpty) {
                  return const WdsEmptyState(
                    icon: Icons.table_chart_outlined,
                    title: 'No decision tables yet',
                    description: 'Create a decision table to model and publish business rules.',
                  );
                }
                final resolvedId = activeId ?? tables.first.id;
                if (activeId == null) {
                  Future.microtask(
                    () =>
                        ref.read(activeDecisionTableIdProvider.notifier).state =
                            resolvedId,
                  );
                }
                return _DecisionTableEditor(tableId: resolvedId);
              },
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _handleMenuAction(
    BuildContext context,
    WidgetRef ref,
    String action,
    List<DmnTableSummary> tables,
    String? activeId,
  ) async {
    final actions = ref.read(dmnTableActionsProvider);
    if (action == 'new') {
      final name = await _promptText(
        context,
        'New decision table',
        'Untitled decision',
      );
      if (name != null && name.trim().isNotEmpty) {
        await actions.createNew(name.trim());
      }
      return;
    }
    if (tables.isEmpty) return;
    final currentSummary = activeId != null
        ? tables.firstWhere((t) => t.id == activeId, orElse: () => tables.first)
        : tables.first;
    final current = ref.read(dmnControllerProvider(currentSummary.id)).table;

    switch (action) {
      case 'duplicate':
        if (current != null) await actions.duplicate(current);
        break;
      case 'rename':
        if (current == null) break;
        final name = await _promptText(
          context,
          'Rename decision table',
          current.name,
        );
        if (name != null && name.trim().isNotEmpty)
          await actions.rename(current, name.trim());
        break;
      case 'delete':
        final confirmed = await _confirmDeleteDraft(
          context,
          title: 'Delete the draft of "${currentSummary.name}"?',
          message: 'Published versions are immutable and stay available to the processes that use them.',
        );
        if (confirmed) await actions.deleteDraft(currentSummary.id, tables);
        break;
      case 'import-xlsx':
        await _importRulesFromXlsx(context, ref, currentSummary.id);
        break;
      case 'export-xlsx':
        if (current != null) await _exportRulesToXlsx(context, ref, current);
        break;
      case 'export':
        if (current != null && context.mounted)
          _showXmlExportDialog(context, current.toDmnXml());
        break;
    }
  }


  Future<bool> _confirmDeleteDraft(BuildContext context, String name) async {
    return await showDialog<bool>(
          context: context,
          builder: (ctx) => AlertDialog(
            backgroundColor: AppColors.darkSurfaceRaised,
            title: Text('Delete the draft of "$name"?'),
            content: const Text(
              'Published versions are immutable and stay available to the processes that use them.',
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(ctx, false),
                child: const Text('Cancel'),
              ),
              ElevatedButton(
                onPressed: () => Navigator.pop(ctx, true),
                style: ElevatedButton.styleFrom(
                  backgroundColor: AppColors.danger,
                ),
                child: const Text('Delete draft'),
              ),
            ],
          ),
        ) ??
        false;
  }

  Future<String?> _promptText(
    BuildContext context,
    String title,
    String initial,
  ) {
    final ctrl = TextEditingController(text: initial);
    return showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: AppColors.darkSurfaceRaised,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(WdsRadius.lg),
        ),
        title: Text(title),
        content: TextField(controller: ctrl, autofocus: true),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Cancel'),
          ),
          ElevatedButton(
            onPressed: () => Navigator.pop(ctx, ctrl.text),
            child: const Text('Save'),
          ),
        ],
      ),
    );
  }

  void _showXmlExportDialog(BuildContext context, String xml) {
    showDialog<void>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: AppColors.darkSurfaceRaised,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(WdsRadius.lg),
        ),
        title: const Text('DMN 1.3 XML'),
        content: SizedBox(
          width: 560,
          height: 420,
          child: SingleChildScrollView(
            child: SelectableText(
              xml,
              style: const TextStyle(fontSize: 11, fontFamily: 'monospace'),
            ),
          ),
        ),
        actions: [
          TextButton.icon(
            onPressed: () {
              Clipboard.setData(ClipboardData(text: xml));
              Navigator.pop(ctx);
            },
            icon: const Icon(Icons.copy_rounded, size: 15),
            label: const Text('Copy to clipboard'),
          ),
          ElevatedButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Close'),
          ),
        ],
      ),
    );
  }
}


Future<bool> _confirmDiscardEdits(
  BuildContext context, {
  required String what,
  required Future<void> Function() save,
}) async {
  final choice = await showDialog<String>(
    context: context,
    builder: (dialogContext) => AlertDialog(
      title: const Text('Unsaved changes'),
      content: Text('Save changes to $what before switching?'),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(dialogContext, 'cancel'),
          child: const Text('Cancel'),
        ),
        TextButton(
          onPressed: () => Navigator.pop(dialogContext, 'discard'),
          child: const Text('Discard'),
        ),
        FilledButton(
          onPressed: () => Navigator.pop(dialogContext, 'save'),
          child: const Text('Save'),
        ),
      ],
    ),
  );
  if (choice == 'save') {
    await save();
    return true;
  }
  return choice == 'discard';
}

Future<bool> _confirmDeleteDraft(
  BuildContext context, {
  required String title,
  required String message,
}) async {
  return await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: Text(title),
          content: Text(message),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              style: FilledButton.styleFrom(
                backgroundColor: AppColors.danger,
              ),
              onPressed: () => Navigator.pop(dialogContext, true),
              child: const Text('Delete draft'),
            ),
          ],
        ),
      ) ??
      false;
}

