part of '../dmn_screen.dart';

class _DecisionTableEditor extends ConsumerWidget {
  const _DecisionTableEditor({required this.tableId});
  final String tableId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final editorState = ref.watch(dmnControllerProvider(tableId));
    final controller = ref.read(dmnControllerProvider(tableId).notifier);

    if (editorState.loading) return const LoadingView();
    if (editorState.table == null) {
      return WdsEmptyState(
        icon: Icons.error_outline_rounded,
        title: 'Decision table unavailable',
        description: editorState.error ?? 'This decision cannot be shown.',
      );
    }
    final table = editorState.table!;
    final overlaps = ref.watch(decisionTableOverlapsProvider(table));
    final filter = ref.watch(dmnRuleFilterProvider(tableId));

    reportUnsaved(ref, 'dmn:$tableId', editorState.dirty);


    Future<void> importExcel() async {
      try {
        final bytes = await ref.read(dmnExcelFilePortProvider).pickWorkbook();
        if (bytes == null || !context.mounted) return;
        final inspection = inspectExcelWorkbook(bytes);
        if (inspection.error != null) {
          await showDialog<void>(
            context: context,
            builder: (dialogContext) => _DmnExcelImportPreview(
              result: DmnExcelImport(error: inspection.error),
              existingRuleCount: table.rules.length,
            ),
          );
          return;
        }
        final options = await showDmnExcelImportMappingDialog(
          context,
          table: table,
          inspection: inspection,
        );
        if (options == null || !context.mounted) return;

        final imported = rulesFromExcel(
          bytes,
          table,
          controller.newRuleId,
          options: options,
        );
        if (imported.error != null) {
          await showDialog<void>(
            context: context,
            builder: (dialogContext) => _DmnExcelImportPreview(
              result: imported,
              existingRuleCount: table.rules.length,
            ),
          );
          return;
        }
        final duplicateAnalysis = DmnExcelDuplicateAnalysis.analyze(
          existingTable: table,
          importedRules: imported.rules,
        );
        final candidate = table.copyWith(
          rules: [...table.rules, ...imported.rules],
        );
        final validation = await ref
            .read(dmnRepositoryPortProvider)
            .validateTable(candidate);
        if (!context.mounted) return;
        if (!identical(controller.state.table, table)) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('The decision table changed during import. Please retry.'),
            ),
          );
          return;
        }
        final selection = await showDialog<DmnExcelImportSelection>(
          context: context,
          builder: (dialogContext) => _DmnExcelImportPreview(
            result: imported,
            existingRuleCount: table.rules.length,
            validation: validation,
            duplicateAnalysis: duplicateAnalysis,
            existingTable: table,
            validateRules: (editedRules) {
              final editedCandidate = table.copyWith(
                rules: [...table.rules, ...editedRules],
              );
              return ref
                  .read(dmnRepositoryPortProvider)
                  .validateTable(editedCandidate);
            },
          ),
        );
        if (selection != null &&
            context.mounted &&
            !identical(controller.state.table, table)) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('The decision table changed during import. Please retry.'),
            ),
          );
          return;
        }
        if (selection != null && context.mounted && selection.rules.isNotEmpty) {
          controller.appendRules(selection.rules);
          final skipped = selection.skippedDuplicateCount;
          final message = skipped == 0
              ? '${selection.rules.length} rules imported.'
              : '${selection.rules.length} rules imported; $skipped duplicates skipped.';
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text(message)),
          );
        } else if (selection != null && context.mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(content: Text('No rules imported. All rows were duplicates.')),
          );
        }
      } catch (error) {
        if (!context.mounted) return;
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Excel import failed: $error')),
        );
      }
    }

    Future<void> exportExcel() async {
      try {
        final bytes = rulesToExcel(table);
        await ref.read(dmnExcelFilePortProvider).saveWorkbook(
          bytes,
          suggestedFileName: '${table.name}.xlsx',
        );
      } catch (error) {
        if (!context.mounted) return;
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Excel export failed: $error')),
        );
      }
    }

    void saveDraft() {
      if (editorState.dirty && !editorState.saving) controller.save();
    }

    return CallbackShortcuts(
      bindings: {
        const SingleActivator(LogicalKeyboardKey.keyS, control: true):
            saveDraft,
        const SingleActivator(LogicalKeyboardKey.keyS, meta: true): saveDraft,
        const SingleActivator(LogicalKeyboardKey.keyZ, control: true):
            controller.undo,
        const SingleActivator(LogicalKeyboardKey.keyZ, meta: true):
            controller.undo,
        const SingleActivator(LogicalKeyboardKey.keyY, control: true):
            controller.redo,
        const SingleActivator(
          LogicalKeyboardKey.keyZ,
          control: true,
          shift: true,
        ): controller.redo,
        const SingleActivator(LogicalKeyboardKey.keyZ, meta: true, shift: true):
            controller.redo,
      },
      child: LayoutBuilder(
        builder: (context, constraints) {
          final narrow = constraints.maxWidth < 980;
          final grid = _DecisionGrid(
            table: table,
            controller: controller,
            dirty: editorState.dirty,
            saving: editorState.saving,
            canUndo: editorState.canUndo,
            canRedo: editorState.canRedo,
            epoch: editorState.epoch,
            filter: filter,
            onFilter: (v) =>
                ref.read(dmnRuleFilterProvider(tableId).notifier).state = v,
            overlaps: overlaps,
            report: editorState.report,
            publishedVersion: editorState.publishedVersion,
            error: editorState.error,
            onImportExcel: importExcel,
            onExportExcel: exportExcel,
          );
          final test = _TestPanel(table: table);
          if (narrow) {
            return SingleChildScrollView(
              child: Column(children: [grid, const SizedBox(height: 16), test]),
            );
          }
          return Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(flex: 3, child: grid),
              const SizedBox(width: 16),
              SizedBox(width: 340, child: test),
            ],
          );
        },
      ),
    );
  }
}

