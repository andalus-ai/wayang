part of '../dmn_screen.dart';

class _DecisionGrid extends StatelessWidget {
  const _DecisionGrid({
    required this.table,
    required this.controller,
    required this.dirty,
    required this.saving,
    required this.canUndo,
    required this.canRedo,
    required this.epoch,
    required this.filter,
    required this.onFilter,
    required this.overlaps,
    required this.report,
    required this.publishedVersion,
    required this.error,
    required this.onImportExcel,
    required this.onExportExcel,
  });
  final DmnDecisionTable table;
  final DmnController controller;
  final bool dirty;
  final bool saving;
  final bool canUndo;
  final bool canRedo;
  final int epoch;
  final String filter;
  final ValueChanged<String> onFilter;
  final List<DmnOverlapWarning> overlaps;
  final ValidationReport? report;
  final int? publishedVersion;
  final String? error;
  final Future<void> Function() onImportExcel;
  final Future<void> Function() onExportExcel;

  @override
  Widget build(BuildContext context) {
    final visible = filterRuleIndexes(table, filter);
    return WdsSurface(
      padding: const EdgeInsets.all(18),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Container(
                width: 30,
                height: 30,
                alignment: Alignment.center,
                decoration: BoxDecoration(
                  color: AppColors.primaryBright.withValues(alpha: 0.16),
                  borderRadius: BorderRadius.circular(8),
                  border: Border.all(
                    color: AppColors.primaryBright.withValues(alpha: 0.4),
                  ),
                ),
                child: Text(
                  table.hitPolicy.glyph,
                  style: const TextStyle(
                    fontWeight: FontWeight.w800,
                    color: AppColors.primaryBright,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: DropdownButton<DmnHitPolicy>(
                  value: table.hitPolicy,
                  underline: const SizedBox.shrink(),
                  dropdownColor: AppColors.darkSurfaceRaised,
                  style: const TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w700,
                    color: AppColors.textPrimaryDark,
                  ),
                  items: DmnHitPolicy.values
                      .map(
                        (h) => DropdownMenuItem(
                          value: h,
                          child: Text('${h.glyph} — ${h.label}'),
                        ),
                      )
                      .toList(),
                  onChanged: (v) {
                    if (v != null) controller.setHitPolicy(v);
                  },
                ),
              ),
              if (table.hitPolicy == DmnHitPolicy.collect)
                Padding(
                  padding: const EdgeInsets.only(right: 10),
                  child: DropdownButton<String>(
                    value: table.collectAggregator,
                    hint: const Text(
                      'No aggregation',
                      style: TextStyle(fontSize: 12),
                    ),
                    underline: const SizedBox.shrink(),
                    dropdownColor: AppColors.darkSurfaceRaised,
                    items: const [
                      DropdownMenuItem(value: 'SUM', child: Text('SUM')),
                      DropdownMenuItem(value: 'MIN', child: Text('MIN')),
                      DropdownMenuItem(value: 'MAX', child: Text('MAX')),
                      DropdownMenuItem(value: 'COUNT', child: Text('COUNT')),
                    ],
                    onChanged: controller.setCollectAggregator,
                  ),
                ),
              if (dirty)
                Padding(
                  padding: const EdgeInsets.only(right: 10),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: const [
                      Icon(Icons.circle, size: 6, color: AppColors.warning),
                      SizedBox(width: 5),
                      Text(
                        'Unsaved',
                        style: TextStyle(
                          fontSize: 11,
                          color: AppColors.textMutedDark,
                        ),
                      ),
                    ],
                  ),
                ),
              IconButton(
                tooltip: 'Undo (Ctrl+Z)',
                icon: const Icon(Icons.undo_rounded, size: 18),
                onPressed: canUndo ? controller.undo : null,
              ),
              IconButton(
                tooltip: 'Redo (Ctrl+Y)',
                icon: const Icon(Icons.redo_rounded, size: 18),
                onPressed: canRedo ? controller.redo : null,
              ),
              const SizedBox(width: 6),
              PopupMenuButton<String>(
                tooltip: 'Excel import and export',
                icon: const Icon(Icons.table_view_outlined, size: 18),
                onSelected: (action) {
                  if (action == 'import') onImportExcel();
                  if (action == 'export') onExportExcel();
                },
                itemBuilder: (context) => const [
                  PopupMenuItem(
                    value: 'import',
                    child: ListTile(
                      dense: true,
                      leading: Icon(Icons.upload_file_outlined),
                      title: Text('Import from Excel'),
                    ),
                  ),
                  PopupMenuItem(
                    value: 'export',
                    child: ListTile(
                      dense: true,
                      leading: Icon(Icons.download_outlined),
                      title: Text('Export to Excel'),
                    ),
                  ),
                ],
              ),
              OutlinedButton.icon(
                onPressed: controller.validate,
                icon: const Icon(Icons.fact_check_outlined, size: 15),
                label: const Text('Validate'),
              ),
              const SizedBox(width: 8),
              OutlinedButton.icon(
                onPressed: saving ? null : () => controller.save(),
                icon: saving
                    ? const SizedBox(
                        width: 13,
                        height: 13,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : const Icon(Icons.save_outlined, size: 15),
                label: const Text('Save draft'),
              ),
              const SizedBox(width: 8),
              ElevatedButton.icon(
                onPressed: saving ? null : () => controller.publish(),
                icon: saving
                    ? const SizedBox(
                        width: 13,
                        height: 13,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : const Icon(Icons.rocket_launch_outlined, size: 15),
                label: Text(saving ? 'Working…' : 'Publish'),
              ),
            ],
          ),
          const SizedBox(height: 4),
          Text(
            table.hitPolicy.description,
            style: Theme.of(context).textTheme.bodySmall,
          ),
          const SizedBox(height: 6),
          const Text(
            'Entries are expressions: quote text ("gold", output "high"); "-" matches anything; ranges like [100..500] and tests like > 5000 work.',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
          ),
          if (error != null) ...[
            const SizedBox(height: 10),
            Text(
              error!,
              style: const TextStyle(fontSize: 12, color: AppColors.danger),
            ),
          ],
          if (publishedVersion != null) ...[
            const SizedBox(height: 10),
            Text(
              'Published as version $publishedVersion.',
              style: const TextStyle(fontSize: 12, color: AppColors.success),
            ),
          ],
          if (report != null) ...[
            const SizedBox(height: 10),
            if (report!.items.isEmpty)
              const Text(
                'Valid: no problems found.',
                style: TextStyle(fontSize: 12, color: AppColors.success),
              )
            else
              ...report!.items.map(
                (i) => Text(
                  '${i.isError ? 'Error' : 'Warning'}: ${i.message}',
                  style: TextStyle(
                    fontSize: 12,
                    color: i.isError ? AppColors.danger : AppColors.warning,
                  ),
                ),
              ),
          ],
          if (overlaps.isNotEmpty) ...[
            const SizedBox(height: 12),
            Container(
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: AppColors.warning.withValues(alpha: 0.08),
                borderRadius: BorderRadius.circular(WdsRadius.sm),
                border: Border.all(
                  color: AppColors.warning.withValues(alpha: 0.3),
                ),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: const [
                      Icon(
                        Icons.warning_amber_rounded,
                        size: 14,
                        color: AppColors.warning,
                      ),
                      SizedBox(width: 6),
                      Text(
                        'Possible rule overlaps (UNIQUE policy)',
                        style: TextStyle(
                          fontSize: 11.5,
                          fontWeight: FontWeight.w700,
                          color: AppColors.warning,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 6),
                  ...overlaps.map(
                    (o) => Text(
                      'Rules "${o.ruleIdA}" and "${o.ruleIdB}" may both match on "${o.columnLabel}".',
                      style: const TextStyle(
                        fontSize: 11,
                        color: AppColors.textSecondaryDark,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ],
          const SizedBox(height: 12),
          Row(
            children: [
              SizedBox(
                width: 280,
                child: TextField(
                  onChanged: onFilter,
                  style: const TextStyle(fontSize: 12.5),
                  decoration: const InputDecoration(
                    isDense: true,
                    prefixIcon: Icon(Icons.search_rounded, size: 16),
                    hintText: 'Filter rules (any word, any column)',
                  ),
                ),
              ),
              const SizedBox(width: 12),
              if (filter.trim().isNotEmpty)
                Text(
                  visible.isEmpty
                      ? 'No rule matches'
                      : '${visible.length} of ${table.rules.length} rules (reordering is off while filtering)',
                  style: const TextStyle(
                    fontSize: 11.5,
                    color: AppColors.textMutedDark,
                  ),
                ),
            ],
          ),
          const SizedBox(height: 12),
          Expanded(
            child: SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: SingleChildScrollView(
                child: DataTable(
                  headingRowColor: WidgetStateProperty.all(
                    AppColors.darkSurfaceRaised,
                  ),
                  columns: [
                    const DataColumn(label: Text('#')),
                    for (var i = 0; i < table.inputs.length; i++)
                      DataColumn(
                        label: _ColumnHeader(
                          label: table.inputs[i].label,
                          sublabel: table.inputs[i].expression,
                          color: AppColors.info,
                          onDelete: () =>
                              controller.removeInputColumn(table.inputs[i].id),
                        ),
                      ),
                    for (var i = 0; i < table.outputs.length; i++)
                      DataColumn(
                        label: _ColumnHeader(
                          label: table.outputs[i].label,
                          sublabel: table.outputs[i].type.label,
                          color: AppColors.success,
                          onDelete: () => controller.removeOutputColumn(
                            table.outputs[i].id,
                          ),
                        ),
                      ),
                    const DataColumn(label: Text('Annotation')),
                    const DataColumn(label: Text('')),
                  ],
                  rows: [
                    for (final r in visible)
                      DataRow(
                        key: ValueKey(table.rules[r].id),
                        cells: [
                          DataCell(
                            Text(
                              '${r + 1}',
                              style: const TextStyle(
                                color: AppColors.textMutedDark,
                              ),
                            ),
                          ),
                          for (var i = 0; i < table.inputs.length; i++)
                            DataCell(
                              _EntryField(
                                key: ValueKey(
                                  'in-$epoch-${table.rules[r].id}-${table.inputs[i].id}',
                                ),
                                value: i < table.rules[r].inputEntries.length
                                    ? table.rules[r].inputEntries[i]
                                    : '-',
                                color: AppColors.info,
                                onChanged: (v) => controller.setInputEntry(
                                  table.rules[r].id,
                                  i,
                                  v,
                                ),
                              ),
                            ),
                          for (var i = 0; i < table.outputs.length; i++)
                            DataCell(
                              _EntryField(
                                key: ValueKey(
                                  'out-$epoch-${table.rules[r].id}-${table.outputs[i].id}',
                                ),
                                value: i < table.rules[r].outputEntries.length
                                    ? table.rules[r].outputEntries[i]
                                    : '',
                                color: AppColors.success,
                                onChanged: (v) => controller.setOutputEntry(
                                  table.rules[r].id,
                                  i,
                                  v,
                                ),
                              ),
                            ),
                          DataCell(
                            _EntryField(
                              key: ValueKey('note-$epoch-${table.rules[r].id}'),
                              value: table.rules[r].annotation,
                              color: AppColors.textMutedDark,
                              onChanged: (v) => controller.setRuleAnnotation(
                                table.rules[r].id,
                                v,
                              ),
                            ),
                          ),
                          DataCell(
                            Row(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                IconButton(
                                  tooltip: 'Move up',
                                  visualDensity: VisualDensity.compact,
                                  icon: const Icon(
                                    Icons.arrow_upward_rounded,
                                    size: 15,
                                  ),
                                  onPressed: filter.isNotEmpty || r == 0
                                      ? null
                                      : () => controller.moveRule(
                                          table.rules[r].id,
                                          -1,
                                        ),
                                ),
                                IconButton(
                                  tooltip: 'Move down',
                                  visualDensity: VisualDensity.compact,
                                  icon: const Icon(
                                    Icons.arrow_downward_rounded,
                                    size: 15,
                                  ),
                                  onPressed:
                                      filter.isNotEmpty ||
                                          r == table.rules.length - 1
                                      ? null
                                      : () => controller.moveRule(
                                          table.rules[r].id,
                                          1,
                                        ),
                                ),
                                IconButton(
                                  tooltip: 'Duplicate rule',
                                  visualDensity: VisualDensity.compact,
                                  icon: const Icon(
                                    Icons.copy_rounded,
                                    size: 15,
                                  ),
                                  onPressed: () => controller.duplicateRule(
                                    table.rules[r].id,
                                  ),
                                ),
                                IconButton(
                                  tooltip: 'Delete rule',
                                  visualDensity: VisualDensity.compact,
                                  icon: const Icon(
                                    Icons.delete_outline_rounded,
                                    size: 16,
                                    color: AppColors.danger,
                                  ),
                                  onPressed: () =>
                                      controller.removeRule(table.rules[r].id),
                                ),
                              ],
                            ),
                          ),
                        ],
                      ),
                  ],
                ),
              ),
            ),
          ),
          const SizedBox(height: 10),
          Row(
            children: [
              OutlinedButton.icon(
                onPressed: controller.addRule,
                icon: const Icon(Icons.add_rounded, size: 15),
                label: const Text('Add rule'),
              ),
              const SizedBox(width: 8),
              OutlinedButton.icon(
                onPressed: () async {
                  await Clipboard.setData(
                    ClipboardData(text: rulesToCsv(table)),
                  );
                  if (context.mounted)
                    showToast(
                      context,
                      'Copied ${table.rules.length} rules as CSV.',
                    );
                },
                icon: const Icon(Icons.content_copy_rounded, size: 15),
                label: const Text('Copy CSV'),
              ),
              OutlinedButton.icon(
                onPressed: () => _pasteCsv(context),
                icon: const Icon(Icons.content_paste_rounded, size: 15),
                label: const Text('Paste CSV'),
              ),
              OutlinedButton.icon(
                onPressed: () => _promptColumn(
                  context,
                  'Add input column',
                  controller.addInputColumn,
                ),
                icon: const Icon(Icons.view_column_outlined, size: 15),
                label: const Text('Add input'),
              ),
              const SizedBox(width: 8),
              OutlinedButton.icon(
                onPressed: () => _promptColumn(
                  context,
                  'Add output column',
                  controller.addOutputColumn,
                ),
                icon: const Icon(Icons.view_column_outlined, size: 15),
                label: const Text('Add output'),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Future<void> _pasteCsv(BuildContext context) async {
    final text = await showDialog<String>(
      context: context,
      builder: (ctx) {
        final c = TextEditingController();
        return AlertDialog(
          title: const Text('Paste rules from CSV'),
          content: SizedBox(
            width: 520,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text(
                  'First row: column labels of this table (and optionally Note). Rows are added after the existing rules.',
                  style: TextStyle(fontSize: 12),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: c,
                  autofocus: true,
                  minLines: 8,
                  maxLines: 12,
                  style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
                  decoration: const InputDecoration(
                    border: OutlineInputBorder(),
                  ),
                ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(ctx, c.text),
              child: const Text('Add rules'),
            ),
          ],
        );
      },
    );
    if (text == null || text.trim().isEmpty || !context.mounted) return;
    final result = rulesFromCsv(table, text, controller.newRuleId);
    if (result.error != null) {
      showToast(context, result.error!, isError: true);
      return;
    }
    controller.appendRules(result.rules);
    showToast(
      context,
      'Added ${result.rules.length} rules.${result.ignoredColumns.isEmpty ? '' : ' Ignored columns: ${result.ignoredColumns.join(', ')}.'}',
    );
  }

  Future<void> _promptColumn(
    BuildContext context,
    String title,
    void Function(String) onSubmit,
  ) async {
    final ctrl = TextEditingController();
    final result = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: AppColors.darkSurfaceRaised,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(WdsRadius.lg),
        ),
        title: Text(title),
        content: TextField(
          controller: ctrl,
          autofocus: true,
          decoration: const InputDecoration(hintText: 'Column label'),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Cancel'),
          ),
          ElevatedButton(
            onPressed: () => Navigator.pop(ctx, ctrl.text),
            child: const Text('Add'),
          ),
        ],
      ),
    );
    if (result != null && result.trim().isNotEmpty) onSubmit(result.trim());
  }
}

class _ColumnHeader extends StatelessWidget {
  const _ColumnHeader({
    required this.label,
    required this.sublabel,
    required this.color,
    required this.onDelete,
  });
  final String label;
  final String sublabel;
  final Color color;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: 150,
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  label,
                  style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                    color: color,
                  ),
                ),
                if (sublabel.isNotEmpty)
                  Text(
                    sublabel,
                    style: const TextStyle(
                      fontSize: 9.5,
                      color: AppColors.textMutedDark,
                      fontFamily: 'monospace',
                    ),
                  ),
              ],
            ),
          ),
          InkWell(
            onTap: onDelete,
            child: const Icon(
              Icons.close_rounded,
              size: 13,
              color: AppColors.textMutedDark,
            ),
          ),
        ],
      ),
    );
  }
}

class _EntryField extends StatelessWidget {
  const _EntryField({
    super.key,
    required this.value,
    required this.color,
    required this.onChanged,
  });
  final String value;
  final Color color;
  final ValueChanged<String> onChanged;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: 140,
      // Arrow up/down (and Enter) move to the cell above/below; left/right keep moving the caret, Tab moves along the row.
      child: Focus(
        canRequestFocus: false,
        onKeyEvent: (node, event) {
          if (event is! KeyDownEvent) return KeyEventResult.ignored;
          final key = event.logicalKey;
          final scope = FocusScope.of(context);
          if (key == LogicalKeyboardKey.arrowDown ||
              key == LogicalKeyboardKey.enter) {
            return scope.focusInDirection(TraversalDirection.down)
                ? KeyEventResult.handled
                : KeyEventResult.ignored;
          }
          if (key == LogicalKeyboardKey.arrowUp) {
            return scope.focusInDirection(TraversalDirection.up)
                ? KeyEventResult.handled
                : KeyEventResult.ignored;
          }
          return KeyEventResult.ignored;
        },
        child: TextFormField(
          initialValue: value,
          style: TextStyle(fontSize: 12, fontFamily: 'monospace', color: color),
          decoration: const InputDecoration(
            isDense: true,
            border: InputBorder.none,
          ),
          onFieldSubmitted: onChanged,
          onEditingComplete: () {},
          onChanged: onChanged,
        ),
      ),
    );
  }
}

