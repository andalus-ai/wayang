import '../dmn_catalog.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../wds_dmn/core/theme.dart';
import '../../../wds_dmn/core/unsaved_edits.dart';
import '../../../wds_dmn/core/widgets.dart';
import '../../../wds_dmn/design_system/wds.dart';
import '../../../wds_dmn/data/api_client.dart';
import '../../../wds_dmn/data/dmn_csv.dart';
import '../../../wds_dmn/models/dmn.dart';
import '../../../wds_dmn/models/wayang.dart';
import '../../../wds_dmn/providers/app_providers.dart';
import '../../../wds_dmn/providers/dmn_provider.dart';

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
                          if (!await confirmDiscardEdits(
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
              error: (e, _) => ErrorView(message: '$e'),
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
                return _DecisionTableEditor(
                  tableId: resolvedId,
                  allTables: tables,
                );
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
    final currentSummary = activeId != null
        ? tables.firstWhere((t) => t.id == activeId, orElse: () => tables.first)
        : tables.first;
    final current = ref.read(dmnControllerProvider(currentSummary.id)).table;

    switch (action) {
      case 'new':
        final name = await _promptText(
          context,
          'New decision table',
          'Untitled decision',
        );
        if (name != null && name.trim().isNotEmpty)
          await actions.createNew(name.trim());
        break;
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
        final confirmed = await showConfirmDialog(
          context,
          title: 'Delete the draft of "${currentSummary.name}"?',
          message: 'Published versions are immutable and stay available to the processes that use them.',
          confirmLabel: 'Delete draft',
          destructive: true,
        );
        if (confirmed) await actions.deleteDraft(currentSummary.id, tables);
        break;
      case 'export':
        if (current != null && context.mounted)
          _showXmlExportDialog(context, current.toDmnXml());
        break;
    }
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

class _DecisionTableEditor extends ConsumerWidget {
  const _DecisionTableEditor({required this.tableId, required this.allTables});
  final String tableId;
  final List<DmnTableSummary> allTables;

part 'dmn_screen/editor.dart';
part 'dmn_screen/decision_grid.dart';
part 'dmn_screen/test_panel.dart';
