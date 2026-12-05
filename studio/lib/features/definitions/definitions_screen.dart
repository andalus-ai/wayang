import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart' show LogicalKeyboardKey;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme.dart';
import '../../core/unsaved_edits.dart';
import '../../core/utils.dart';
import '../../core/widgets.dart';
import '../../design_system/wds.dart';
import '../../data/api_client.dart';
import '../../data/definition_edit.dart';
import '../../models/wayang.dart';
import '../../providers/app_providers.dart';
import '../mapper/pipeline_builder.dart';
import 'agent_builder.dart';
import 'definition_test_dialog.dart';

/// Definition editor for agents and pipelines. Pipelines expose a visual EIP graph
/// projection alongside JSON editing; both use the same canonical document and API.
/// The starting document for a new definition of [kind].
Map<String, dynamic> newDefinitionTemplate(DefinitionKind kind, String id) => {
      'id': id,
      'name': id,
      if (kind == DefinitionKind.skill) 'instructions': '',
    };

class DefinitionsScreen extends ConsumerStatefulWidget {
  const DefinitionsScreen({super.key, required this.kind});
  final DefinitionKind kind;

  @override
  ConsumerState<DefinitionsScreen> createState() => _DefinitionsScreenState();
}

class _DefinitionsScreenState extends ConsumerState<DefinitionsScreen> {
  String? _id;
  int? _revision;
  final _text = TextEditingController();
  bool _loading = false;
  bool _busy = false; // validate / save / publish in flight
  String _baseline = ''; // the text as loaded or last saved; differs => unsaved edits
  String _query = '';
  bool _visualBuilder = true;
  String? _error;
  String? _info;
  List<ValidationItem> _items = const [];

  @override
  void initState() {
    super.initState();
    _text.addListener(_edited);
  }

  void _edited() {
    if (mounted) setState(() {}); // the dirty marker and the guards read the text
  }

  bool get _dirty => definitionDirty(_id, _text.text, _baseline);

  @override
  void dispose() {
    _text.removeListener(_edited);
    _text.dispose();
    super.dispose();
  }

  /// True when it is fine to leave what is open: nothing unsaved, or the person saved or discarded it.
  Future<bool> _canLeave() async {
    if (!_dirty) return true;
    return confirmDiscardEdits(context, save: _save, what: '"$_id"');
  }

  Future<void> _open(String id) async {
    if (id != _id && !await _canLeave()) return;
    if (!mounted) return;
    setState(() {
      _id = id;
      _loading = true;
      _error = null;
      _info = null;
      _items = const [];
    });
    try {
      final d = await ref.read(repositoryProvider).loadForEditing(widget.kind, id);
      _revision = d.isDraft ? d.revision : null;
      _text.text = const JsonEncoder.withIndent('  ').convert(d.document);
      _baseline = _text.text;
      setState(() => _loading = false);
    } catch (e) {
      setState(() {
        _loading = false;
        _error = errText(e);
      });
    }
  }

  Map<String, dynamic>? _doc() {
    final m = tryParseJsonObject(_text.text);
    if (m == null) setState(() => _error = 'Not a JSON object');
    return m;
  }

  Future<void> _validate() async {
    final doc = _doc();
    if (doc == null || _busy) return;
    setState(() => _busy = true);
    try {
      final r = await ref.read(repositoryProvider).validate(widget.kind, doc);
      if (!mounted) return;
      setState(() {
        _items = r.items;
        _error = null;
        _info = r.valid ? 'Valid.' : null;
      });
    } catch (e) {
      if (mounted) setState(() => _error = errText(e));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<bool> _save() async {
    final doc = _doc();
    final id = _id;
    if (doc == null || id == null || _busy) return false;
    final saving = _text.text;
    setState(() => _busy = true);
    try {
      final saved = await ref.read(repositoryProvider).saveDraft(widget.kind, id, doc, revision: _revision);
      _revision = saved.revision;
      _baseline = saving; // edits typed while the save ran stay unsaved
      ref.invalidate(definitionsProvider(widget.kind));
      if (mounted) {
        setState(() {
          _error = null;
          _info = 'Draft saved (revision ${saved.revision}).';
        });
      }
      return true;
    } catch (e) {
      if (mounted) setState(() => _error = errText(e));
      return false;
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// The server runs the saved draft, so unsaved edits are saved first.
  Future<void> _testRun() async {
    final id = _id;
    if (id == null || _busy) return;
    if (_dirty && !await _save()) return;
    if (mounted) await showDefinitionTestDialog(context, kind: widget.kind, id: id);
  }

  Future<void> _publish() async {
    if (_busy || !await _save()) return;
    setState(() => _busy = true);
    try {
      final v = await ref.read(repositoryProvider).publish(widget.kind, _id!);
      ref.invalidate(definitionsProvider(widget.kind));
      if (mounted) setState(() => _info = 'Published as version ${v.version}.');
    } catch (e) {
      if (mounted) setState(() => _error = errText(e));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _new() async {
    if (!await _canLeave() || !mounted) return;
    final existing = (ref.read(definitionsProvider(widget.kind)).valueOrNull ?? const <DefinitionSummary>[]).map((d) => d.id).toList();
    final ctrl = TextEditingController();
    final id = await showDialog<String>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, set) {
          final problem = ctrl.text.isEmpty ? null : definitionIdProblem(ctrl.text, existing);
          void submit() {
            if (definitionIdProblem(ctrl.text, existing) == null) Navigator.pop(ctx, ctrl.text.trim());
          }

          return AlertDialog(
            title: Text('New ${widget.kind.name}'),
            content: TextField(
              controller: ctrl,
              autofocus: true,
              onChanged: (_) => set(() {}),
              onSubmitted: (_) => submit(),
              decoration: InputDecoration(labelText: 'Id (e.g. support-triage)', errorText: problem),
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Cancel')),
              ElevatedButton(onPressed: definitionIdProblem(ctrl.text, existing) == null ? submit : null, child: const Text('Create')),
            ],
          );
        },
      ),
    );
    if (id == null || !mounted) return;
    setState(() {
      _id = id;
      _revision = null;
      _items = const [];
      _info = null;
      _error = null;
      _baseline = ''; // a new document is unsaved until it is saved
      _text.text = const JsonEncoder.withIndent('  ').convert(newDefinitionTemplate(widget.kind, _id!));
    });
  }

  Future<void> _backToList() async {
    if (!await _canLeave() || !mounted) return;
    setState(() => _id = null);
  }

  Widget _buildListPane(AsyncValue<List<DefinitionSummary>> list) {
    return list.when(
      loading: () => const LoadingView(),
      error: (e, _) => ErrorView(message: errText(e), needsSettings: needsSettings(e)),
      data: (all) {
        final items = filterDefinitions(all, _query);
        return WdsSurface(
          padding: const EdgeInsets.all(12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(child: Text('Library', style: Theme.of(context).textTheme.titleSmall)),
                  WdsBadge(label: '\${items.length}', tone: WdsBadgeTone.neutral, dense: true),
                ],
              ),
              const SizedBox(height: 10),
              WdsSearchField(
                hint: 'Search \${widget.kind.label.toLowerCase()}',
                onChanged: (value) => setState(() => _query = value),
              ),
              const SizedBox(height: 8),
              if (all.isEmpty)
                Padding(
                  padding: const EdgeInsets.all(12),
                  child: Text('No \${widget.kind.label.toLowerCase()} yet. Create one with New.', style: Theme.of(context).textTheme.bodySmall),
                )
              else if (items.isEmpty)
                Padding(
                  padding: const EdgeInsets.all(12),
                  child: Text('Nothing matches your search.', style: Theme.of(context).textTheme.bodySmall),
                ),
              Expanded(
                child: ListView(
                  children: [
                    for (final definition in items)
                      ListTile(
                        dense: true,
                        selected: definition.id == _id,
                        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
                        title: Text(
                          '\${definition.id == _id && _dirty ? '• ' : ''}\${definition.name}',
                          overflow: TextOverflow.ellipsis,
                        ),
                        subtitle: Text(
                          definition.isPublished
                              ? 'v\${definition.latestVersion}\${definition.hasDraft ? ' · Draft changes' : ''}'
                              : 'Draft only',
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                        onTap: () => _open(definition.id),
                      ),
                  ],
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _buildEditorPane(BuildContext context) {
    if (_id == null) {
      return const WdsEmptyState(
        icon: Icons.edit_note_rounded,
        title: 'Pick or create a definition',
        description: 'Choose an item from the library or create a new one to start editing.',
      );
    }
    if (_loading) return const LoadingView();

    final supportsVisualBuilder = widget.kind == DefinitionKind.pipeline ||
        widget.kind == DefinitionKind.agent ||
        widget.kind == DefinitionKind.skill;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          runSpacing: 10,
          spacing: 12,
          children: [
            Text(_id!, style: Theme.of(context).textTheme.titleMedium),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                if (supportsVisualBuilder)
                  SegmentedButton<bool>(
                    showSelectedIcon: false,
                    segments: [
                      ButtonSegment(
                        value: true,
                        icon: Icon(
                          widget.kind == DefinitionKind.pipeline
                              ? Icons.account_tree_outlined
                              : Icons.tune_rounded,
                          size: 15,
                        ),
                        label: Text(widget.kind == DefinitionKind.pipeline ? 'Graph' : 'Form'),
                      ),
                      const ButtonSegment(value: false, icon: Icon(Icons.code_rounded, size: 15), label: Text('JSON')),
                    ],
                    selected: {_visualBuilder},
                    onSelectionChanged: (value) => setState(() => _visualBuilder = value.first),
                  ),
                if (_busy)
                  const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2)),
                OutlinedButton(onPressed: _busy ? null : _validate, child: const Text('Validate')),
                if (widget.kind == DefinitionKind.pipeline || widget.kind == DefinitionKind.agent)
                  OutlinedButton.icon(
                    key: const ValueKey('definition-test-run'),
                    onPressed: _busy ? null : _testRun,
                    icon: const Icon(Icons.science_outlined, size: 15),
                    label: const Text('Test run'),
                  ),
                OutlinedButton(onPressed: _busy ? null : _save, child: Text(_dirty ? 'Save draft *' : 'Save draft')),
                FilledButton(onPressed: _busy ? null : _publish, child: const Text('Publish')),
              ],
            ),
          ],
        ),
        if (_error != null)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: WdsAlert(message: _error!, tone: WdsAlertTone.danger),
          ),
        if (_info != null)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: WdsAlert(message: _info!, tone: WdsAlertTone.success),
          ),
        for (final item in _items)
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: Text(
              '\${item.isError ? 'Error' : 'Warning'}\${item.elementId == null ? '' : ' (\${item.elementId})'}: \${item.message}',
              style: TextStyle(fontSize: 12, color: item.isError ? AppColors.danger : AppColors.warning),
            ),
          ),
        const SizedBox(height: 10),
        Expanded(
          child: widget.kind == DefinitionKind.skill && _visualBuilder
              ? AgentBuilder(
                  controller: _text,
                  skill: true,
                  id: _id!,
                  loadReusable: () => ref.read(reusableToolsProvider.future),
                  loadToolTypes: () => ref.read(toolTypesProvider.future),
                )
              : widget.kind == DefinitionKind.agent && _visualBuilder
                  ? AgentBuilder(
                      controller: _text,
                      loadReusable: () => ref.read(reusableToolsProvider.future),
                      loadToolTypes: () => ref.read(toolTypesProvider.future),
                      loadSkillIds: () async => [
                        for (final definition in await ref.read(definitionsProvider(DefinitionKind.skill).future))
                          if (definition.isPublished) definition.id,
                      ],
                    )
                  : widget.kind == DefinitionKind.pipeline && _visualBuilder
                      ? PipelineBuilder(controller: _text)
                      : TextField(
                          controller: _text,
                          expands: true,
                          maxLines: null,
                          minLines: null,
                          textAlignVertical: TextAlignVertical.top,
                          style: const TextStyle(fontFamily: 'monospace', fontSize: 12.5),
                          decoration: const InputDecoration(border: OutlineInputBorder(), alignLabelWithHint: true),
                        ),
        ),
      ],
    );
  }

  Future<void> _backToList() async {
    if (!await _canLeave() || !mounted) return;
    setState(() => _id = null);
  }

  Widget _buildListPane(AsyncValue<List<DefinitionSummary>> list) {
    return list.when(
      loading: () => const LoadingView(),
      error: (e, _) => ErrorView(message: errText(e), needsSettings: needsSettings(e)),
      data: (all) {
        final items = filterDefinitions(all, _query);
        return WdsSurface(
          padding: const EdgeInsets.all(12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(child: Text('Library', style: Theme.of(context).textTheme.titleSmall)),
                  WdsBadge(label: '\${items.length}', tone: WdsBadgeTone.neutral, dense: true),
                ],
              ),
              const SizedBox(height: 10),
              WdsSearchField(
                hint: 'Search \${widget.kind.label.toLowerCase()}',
                onChanged: (value) => setState(() => _query = value),
              ),
              const SizedBox(height: 8),
              if (all.isEmpty)
                Padding(
                  padding: const EdgeInsets.all(12),
                  child: Text('No \${widget.kind.label.toLowerCase()} yet. Create one with New.', style: Theme.of(context).textTheme.bodySmall),
                )
              else if (items.isEmpty)
                Padding(
                  padding: const EdgeInsets.all(12),
                  child: Text('Nothing matches your search.', style: Theme.of(context).textTheme.bodySmall),
                ),
              Expanded(
                child: ListView(
                  children: [
                    for (final definition in items)
                      ListTile(
                        dense: true,
                        selected: definition.id == _id,
                        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
                        title: Text(
                          '\${definition.id == _id && _dirty ? '• ' : ''}\${definition.name}',
                          overflow: TextOverflow.ellipsis,
                        ),
                        subtitle: Text(
                          definition.isPublished
                              ? 'v\${definition.latestVersion}\${definition.hasDraft ? ' · Draft changes' : ''}'
                              : 'Draft only',
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                        onTap: () => _open(definition.id),
                      ),
                  ],
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _buildEditorPane(BuildContext context) {
    if (_id == null) {
      return const WdsEmptyState(
        icon: Icons.edit_note_rounded,
        title: 'Pick or create a definition',
        description: 'Choose an item from the library or create a new one to start editing.',
      );
    }
    if (_loading) return const LoadingView();

    final supportsVisualBuilder = widget.kind == DefinitionKind.pipeline ||
        widget.kind == DefinitionKind.agent ||
        widget.kind == DefinitionKind.skill;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          runSpacing: 10,
          spacing: 12,
          children: [
            Text(_id!, style: Theme.of(context).textTheme.titleMedium),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                if (supportsVisualBuilder)
                  SegmentedButton<bool>(
                    showSelectedIcon: false,
                    segments: [
                      ButtonSegment(
                        value: true,
                        icon: Icon(widget.kind == DefinitionKind.pipeline ? Icons.account_tree_outlined : Icons.tune_rounded, size: 15),
                        label: Text(widget.kind == DefinitionKind.pipeline ? 'Graph' : 'Form'),
                      ),
                      const ButtonSegment(value: false, icon: Icon(Icons.code_rounded, size: 15), label: Text('JSON')),
                    ],
                    selected: {_visualBuilder},
                    onSelectionChanged: (value) => setState(() => _visualBuilder = value.first),
                  ),
                if (_busy) const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2)),
                OutlinedButton(onPressed: _busy ? null : _validate, child: const Text('Validate')),
                if (widget.kind == DefinitionKind.pipeline || widget.kind == DefinitionKind.agent)
                  OutlinedButton.icon(
                    key: const ValueKey('definition-test-run'),
                    onPressed: _busy ? null : _testRun,
                    icon: const Icon(Icons.science_outlined, size: 15),
                    label: const Text('Test run'),
                  ),
                OutlinedButton(onPressed: _busy ? null : _save, child: Text(_dirty ? 'Save draft *' : 'Save draft')),
                FilledButton(onPressed: _busy ? null : _publish, child: const Text('Publish')),
              ],
            ),
          ],
        ),
        if (_error != null)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: WdsAlert(message: _error!, tone: WdsAlertTone.danger),
          ),
        if (_info != null)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: WdsAlert(message: _info!, tone: WdsAlertTone.success),
          ),
        for (final item in _items)
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: Text(
              '\${item.isError ? 'Error' : 'Warning'}\${item.elementId == null ? '' : ' (\${item.elementId})'}: \${item.message}',
              style: TextStyle(fontSize: 12, color: item.isError ? AppColors.danger : AppColors.warning),
            ),
          ),
        const SizedBox(height: 10),
        Expanded(
          child: widget.kind == DefinitionKind.skill && _visualBuilder
              ? AgentBuilder(
                  controller: _text,
                  skill: true,
                  id: _id!,
                  loadReusable: () => ref.read(reusableToolsProvider.future),
                  loadToolTypes: () => ref.read(toolTypesProvider.future),
                )
              : widget.kind == DefinitionKind.agent && _visualBuilder
                  ? AgentBuilder(
                      controller: _text,
                      loadReusable: () => ref.read(reusableToolsProvider.future),
                      loadToolTypes: () => ref.read(toolTypesProvider.future),
                      loadSkillIds: () async => [
                        for (final definition in await ref.read(definitionsProvider(DefinitionKind.skill).future))
                          if (definition.isPublished) definition.id,
                      ],
                    )
                  : widget.kind == DefinitionKind.pipeline && _visualBuilder
                      ? PipelineBuilder(controller: _text)
                      : TextField(
                          controller: _text,
                          expands: true,
                          maxLines: null,
                          minLines: null,
                          textAlignVertical: TextAlignVertical.top,
                          style: const TextStyle(fontFamily: 'monospace', fontSize: 12.5),
                          decoration: const InputDecoration(border: OutlineInputBorder(), alignLabelWithHint: true),
                        ),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final list = ref.watch(definitionsProvider(widget.kind));
    reportUnsaved(ref, 'definition:\${widget.kind.name}', _dirty);
    return CallbackShortcuts(
      bindings: {
        const SingleActivator(LogicalKeyboardKey.keyS, control: true): _save,
        const SingleActivator(LogicalKeyboardKey.keyS, meta: true): _save,
      },
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            WdsPageHeader(
              eyebrow: 'Definition workspace',
              title: widget.kind.label,
              description: widget.kind == DefinitionKind.pipeline
                  ? 'Compose integration steps visually or edit the underlying JSON. Server validation remains authoritative.'
                  : widget.kind == DefinitionKind.agent
                      ? 'Build an agent with the form or edit the underlying JSON. The server validates before anything can be published.'
                      : widget.kind == DefinitionKind.skill
                          ? 'A skill is reusable know-how: instructions (required) and optional tools. Agents list skills by id; publish a skill before an agent uses it.'
                          : 'JSON editor — the document is validated by the server before it can be published.',
              actions: [WdsButton(label: 'New', icon: Icons.add_rounded, onPressed: _new)],
            ),
            const SizedBox(height: 16),
            Expanded(
              child: LayoutBuilder(
                builder: (context, constraints) {
                  final compact = constraints.maxWidth < 900;
                  if (compact) {
                    if (_id == null) return _buildListPane(list);
                    return Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Align(
                          alignment: Alignment.centerLeft,
                          child: TextButton.icon(
                            key: const ValueKey('definition-back-to-list'),
                            onPressed: _backToList,
                            icon: const Icon(Icons.arrow_back_rounded, size: 17),
                            label: Text('All \${widget.kind.label.toLowerCase()}'),
                          ),
                        ),
                        Expanded(child: _buildEditorPane(context)),
                      ],
                    );
                  }
                  return Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      SizedBox(width: 260, child: _buildListPane(list)),
                      const SizedBox(width: 16),
                      Expanded(child: _buildEditorPane(context)),
                    ],
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }
}
