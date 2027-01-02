import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart' show LogicalKeyboardKey;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wds/wds.dart';
import 'package:wy_agent_core/agent/agent_tool_catalog_item.dart';
import 'package:wy_agent_core/agent/saved_agent.dart';
import 'package:wy_agent_core/mcp/agent_mcp_config.dart';
import 'package:wy_agent_core/mcp/agent_mcp_inspector.dart';
import 'package:wy_studio_core/providers/tools_provider.dart';
import 'package:wy_agent_ds/agent_workspace_mode_selector.dart';
import 'package:wy_agent_ds/widgets/agent_canvas.dart';
import 'package:wy_agent_ds/widgets/agent_delegation_config.dart';
import 'package:wy_agent_ds/widgets/agent_guardrails_mutations.dart';
import 'package:wy_agent_ds/widgets/agent_model_mutations.dart';
import 'package:wy_agent_ds/widgets/agent_mutations.dart';
import 'package:wy_agent_ds/widgets/agent_rag_search_config.dart';
import 'package:wy_agent_ds/widgets/agent_runtime_mutations.dart';
import 'package:wy_agent_ds/widgets/agent_tool_mutations.dart';
import 'package:wy_core/core/unsaved_edits.dart';
import 'package:wy_core/core/utils.dart';
import 'package:wy_core/theme/theme.dart';
import 'package:wy_mapper/mapper/pipeline_builder.dart';
import 'package:wy_network/api/api_client.dart' show errText, needsSettings;
import 'package:wy_schema/definitions/agent_builder.dart';
import 'package:wy_schema/definitions/definition_draft_session.dart';
import 'package:wy_schema/definitions/definition_edit.dart';
import 'package:wy_schema/definitions/definition_helper.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wy_studio_core/providers/definition_provider.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_studio_core/studio/studio_helper.dart';

import '../projects/provider/project_provider.dart';

import 'definition_test_dialog.dart';

class DefinitionsScreen extends ConsumerStatefulWidget {
  const DefinitionsScreen({super.key, required this.kind});
  final DefinitionKind kind;

  @override
  ConsumerState<DefinitionsScreen> createState() => _DefinitionsScreenState();
}

class _DefinitionsScreenState extends ConsumerState<DefinitionsScreen> {
  final _session = DefinitionDraftSession();
  String? get _id => _session.definitionId;
  set _id(String? value) => _session.definitionId = value;
  int? get _revision => _session.revision;
  set _revision(int? value) => _session.revision = value;
  TextEditingController get _text => _session.controller;
  bool _loading = false;
  bool _busy = false; // validate / save / publish in flight
  String _query = '';
  bool _visualBuilder = true;
  AgentWorkspaceMode _agentWorkspaceMode = AgentWorkspaceMode.basic;
  String? _error;
  String? _info;
  List<ValidationItem> _items = const [];
  Future<List<AgentToolCatalogItem>>? _blueprintToolCatalog;
  Future<List<String>>? _blueprintSkillCatalog;
  Future<List<AgentMcpServer>>? _blueprintMcpServers;

  @override
  void initState() {
    super.initState();
    _text.addListener(_edited);
  }

  void _edited() {
    if (mounted)
      setState(() {}); // the dirty marker and the guards read the text
  }

  bool get _dirty => _session.isDirty;

  Future<List<AgentToolCatalogItem>> _loadBlueprintToolCatalog() async {
    final types = await ref.read(toolTypesProvider.future);
    return [
      for (final type in types)
        AgentToolCatalogItem(
          type: type.type,
          label: type.label,
          description: type.description,
          category: type.category,
          source: type.source,
        ),
    ];
  }

  Future<List<String>> _loadBlueprintSkillCatalog() async {
    final definitions = await ref.read(
      definitionsProvider(DefinitionKind.skill).future,
    );
    return [
      for (final definition in definitions)
        if (definition.isPublished) definition.id,
    ];
  }

  void _writeBlueprintDocument(Map<String, dynamic> document) {
    _text.text = const JsonEncoder.withIndent('  ').convert(document);
  }

  Future<void> _addBlueprintTool(String type) async {
    try {
      final types = await ref.read(toolTypesProvider.future);
      final selected = types.firstWhere((entry) => entry.type == type);
      // Re-read after the asynchronous catalog lookup so newer edits are never overwritten.
      final document = tryParseJsonObject(_text.text);
      if (document == null) return;
      final current = readTools(document);
      final rawTool = selected.toTool();
      final added = uniqueTool(
        AgentToolForm(
          name: rawTool.name,
          type: rawTool.type,
          description: rawTool.description,
          config: rawTool.config,
          needsApproval: rawTool.needsApproval,
        ),
        current,
      );
      _writeBlueprintDocument(withTools(document, [...current, added]));
    } catch (error) {
      if (mounted)
        setState(
          () => _error = 'Could not add connector type: ${errText(error)}',
        );
    }
  }

  void _updateBlueprintTool(
    int index,
    String name,
    String description,
    bool needsApproval,
  ) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (updateBlueprintToolMetadata(
      document,
      index: index,
      name: name,
      description: description,
      needsApproval: needsApproval,
    )) {
      _writeBlueprintDocument(document);
    }
  }

  Future<List<AgentSavedAgent>> _loadBlueprintSavedAgents() async {
    final repository = ref.read(repositoryProvider);
    final definitions = await repository.listDefinitions(DefinitionKind.agent);
    final projects = await repository.listProjects().catchError(
          (Object _) => <Project>[],
        );
    return [
      for (final choice in agentBuilderChoices(
        definitions,
        projects,
        currentProject: ref.read(activeProjectIdProvider),
      ))
        if (choice.id != _id)
          AgentSavedAgent(
            id: choice.id,
            name: choice.name,
            projectId: choice.projectId,
            projectName: choice.projectName,
          ),
    ];
  }

  void _updateBlueprintDelegationAgent(int index, String agentId) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (updateBlueprintDelegationAgent(document, index, agentId)) {
      _writeBlueprintDocument(document);
    }
  }

  void _updateBlueprintToolConfig(int index, Map<String, dynamic> config) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (updateBlueprintToolConfig(document, index, config)) {
      _writeBlueprintDocument(document);
    }
  }

  void _updateBlueprintAgentBehavior({
    required String name,
    required String role,
    required String tone,
    required String language,
    required List<String> boundaries,
    required String systemPrompt,
    required String inputTemplate,
  }) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (updateBlueprintAgentBehavior(
      document,
      name: name,
      role: role,
      tone: tone,
      language: language,
      boundaries: boundaries,
      systemPrompt: systemPrompt,
      inputTemplate: inputTemplate,
    )) {
      _writeBlueprintDocument(document);
    }
  }

  void _updateBlueprintLegacyModel(String model) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (updateBlueprintLegacyModel(document, model)) {
      _writeBlueprintDocument(document);
    }
  }

  void _updateBlueprintRuntimeLimits({
    required String maxSteps,
    required String timeoutSeconds,
  }) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (updateBlueprintRuntimeLimits(
      document,
      maxSteps: maxSteps,
      timeoutSeconds: timeoutSeconds,
    )) {
      _writeBlueprintDocument(document);
    }
  }

  void _updateBlueprintGuardrails({
    required String maxOutputChars,
    required List<String> redact,
    required String blockedTerms,
  }) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (updateBlueprintGuardrails(
      document,
      maxOutputChars: maxOutputChars,
      redact: redact,
      blockedTerms: blockedTerms,
    )) {
      _writeBlueprintDocument(document);
    }
  }

  Future<List<AgentMcpServer>> _loadBlueprintMcpServers() async {
    final saved = await ref.read(repositoryProvider).listMcpServers();
    return [
      for (final server in saved)
        AgentMcpServer(
          id: server.id,
          title: server.title,
          endpoint: server.endpoint,
          tools: [
            for (final tool in server.tools)
              AgentMcpTool(
                name: tool.name,
                description: tool.description,
                inputSchema: tool.inputSchema,
                readOnly: tool.readOnly,
                destructive: tool.destructive,
              ),
          ],
        ),
    ];
  }

  void _updateBlueprintMcpConfig(int index, Map<String, dynamic> config) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (updateBlueprintMcpToolConfig(document, index, config)) {
      _writeBlueprintDocument(document);
    }
  }

  void _removeBlueprintTool(int index) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    if (removeBlueprintToolReference(document, index)) {
      _writeBlueprintDocument(document);
    }
  }

  void _addBlueprintSkill(String id) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    final current = readSkills(document);
    if (current.contains(id)) return;
    _writeBlueprintDocument(withSkills(document, [...current, id]));
  }

  void _removeBlueprintSkill(int index) {
    final document = tryParseJsonObject(_text.text);
    if (document == null) return;
    final current = readSkills(document);
    if (index < 0 || index >= current.length) return;
    current.removeAt(index);
    _writeBlueprintDocument(withSkills(document, current));
  }

  @override
  void dispose() {
    _text.removeListener(_edited);
    _session.dispose();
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
      final d =
          await ref.read(repositoryProvider).loadForEditing(widget.kind, id);
      _session.load(
        id: id,
        text: const JsonEncoder.withIndent('  ').convert(d.document),
        revision: d.isDraft ? d.revision : null,
      );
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
    final validating = _session.snapshot();
    setState(() => _busy = true);
    try {
      final r = await ref.read(repositoryProvider).validate(widget.kind, doc);
      if (!mounted || !_session.isCurrent(validating)) return;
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
    final saving = _session.snapshot();
    setState(() => _busy = true);
    try {
      final saved = await ref
          .read(repositoryProvider)
          .saveDraft(widget.kind, id, doc, revision: _revision);
      _session.markSaved(saving, revision: saved.revision);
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
    if (mounted)
      await showDefinitionTestDialog(context, kind: widget.kind, id: id);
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
    final existing = (ref.read(definitionsProvider(widget.kind)).value ??
            const <DefinitionSummary>[])
        .map((d) => d.id)
        .toList();
    final ctrl = TextEditingController();
    final id = await showDialog<String>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, set) {
          final problem = ctrl.text.isEmpty
              ? null
              : definitionIdProblem(ctrl.text, existing);
          void submit() {
            if (definitionIdProblem(ctrl.text, existing) == null)
              Navigator.pop(ctx, ctrl.text.trim());
          }

          return AlertDialog(
            title: Text('New ${widget.kind.name}'),
            content: TextField(
              controller: ctrl,
              autofocus: true,
              onChanged: (_) => set(() {}),
              onSubmitted: (_) => submit(),
              decoration: InputDecoration(
                labelText: 'Id (e.g. support-triage)',
                errorText: problem,
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: const Text('Cancel'),
              ),
              ElevatedButton(
                onPressed: definitionIdProblem(ctrl.text, existing) == null
                    ? submit
                    : null,
                child: const Text('Create'),
              ),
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
      _session.startNew(
        id: id,
        text: const JsonEncoder.withIndent('  ')
            .convert(newDefinitionTemplate(widget.kind, id)),
      );
    });
  }

  Future<void> _backToList() async {
    if (!await _canLeave() || !mounted) return;
    setState(() => _id = null);
  }

  Widget _buildListPane(AsyncValue<List<DefinitionSummary>> list) {
    return list.when(
      loading: () => const LoadingView(),
      error: (e, _) =>
          ErrorView(message: errText(e), needsSettings: needsSettings(e)),
      data: (all) {
        final items = filterDefinitions(all, _query);
        return WdsSurface(
          padding: const EdgeInsets.all(12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Text(
                      'Library',
                      style: Theme.of(context).textTheme.titleSmall,
                    ),
                  ),
                  WdsBadge(
                    label: '${items.length}',
                    tone: WdsBadgeTone.neutral,
                    dense: true,
                  ),
                ],
              ),
              const SizedBox(height: 10),
              WdsSearchField(
                hint: 'Search ${widget.kind.label.toLowerCase()}',
                onChanged: (value) => setState(() => _query = value),
              ),
              const SizedBox(height: 8),
              if (all.isEmpty)
                Padding(
                  padding: const EdgeInsets.all(12),
                  child: Text(
                    'No ${widget.kind.label.toLowerCase()} yet. Create one with New.',
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                )
              else if (items.isEmpty)
                Padding(
                  padding: const EdgeInsets.all(12),
                  child: Text(
                    'Nothing matches your search.',
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ),
              Expanded(
                child: ListView(
                  children: [
                    for (final definition in items)
                      ListTile(
                        dense: true,
                        selected: definition.id == _id,
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(8),
                        ),
                        title: Text(
                          '${definition.id == _id && _dirty ? '• ' : ''}${definition.name}',
                          overflow: TextOverflow.ellipsis,
                        ),
                        subtitle: Text(
                          definition.isPublished
                              ? 'v${definition.latestVersion}${definition.hasDraft ? ' · Draft changes' : ''}'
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
        description:
            'Choose an item from the library or create a new one to start editing.',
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
                if (widget.kind == DefinitionKind.agent)
                  AgentWorkspaceModeSelector(
                    mode: _agentWorkspaceMode,
                    onChanged: (mode) =>
                        setState(() => _agentWorkspaceMode = mode),
                  )
                else if (supportsVisualBuilder)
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
                        label: Text(
                          widget.kind == DefinitionKind.pipeline
                              ? 'Graph'
                              : 'Form',
                        ),
                      ),
                      const ButtonSegment(
                        value: false,
                        icon: Icon(Icons.code_rounded, size: 15),
                        label: Text('JSON'),
                      ),
                    ],
                    selected: {_visualBuilder},
                    onSelectionChanged: (value) =>
                        setState(() => _visualBuilder = value.first),
                  ),
                if (_busy)
                  const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  ),
                OutlinedButton(
                  onPressed: _busy ? null : _validate,
                  child: const Text('Validate'),
                ),
                if (widget.kind == DefinitionKind.pipeline ||
                    widget.kind == DefinitionKind.agent)
                  OutlinedButton.icon(
                    key: const ValueKey('definition-test-run'),
                    onPressed: _busy ? null : _testRun,
                    icon: const Icon(Icons.science_outlined, size: 15),
                    label: const Text('Test run'),
                  ),
                OutlinedButton(
                  onPressed: _busy ? null : _save,
                  child: Text(_dirty ? 'Save draft *' : 'Save draft'),
                ),
                FilledButton(
                  onPressed: _busy ? null : _publish,
                  child: const Text('Publish'),
                ),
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
              '${item.isError ? 'Error' : 'Warning'}${item.elementId == null ? '' : ' (${item.elementId})'}: ${item.message}',
              style: TextStyle(
                fontSize: 12,
                color: item.isError ? AppColors.danger : AppColors.warning,
              ),
            ),
          ),
        const SizedBox(height: 10),
        Expanded(
          child: widget.kind == DefinitionKind.skill && _visualBuilder
              ? AgentBuilder(
                  controller: _text,
                  skill: true,
                  id: _id!,
                  loadReusable: () async => [
                    for (final r in await ref.read(reusableToolsProvider.future))
                      ReusableTool(
                        r.source,
                        AgentToolForm(
                          name: r.tool.name,
                          type: r.tool.type,
                          description: r.tool.description,
                          config: r.tool.config,
                          needsApproval: r.tool.needsApproval,
                        ),
                      ),
                  ],
                  loadToolTypes: () async => [
                    for (final t in await ref.read(toolTypesProvider.future))
                      ToolTypeInfo(
                        type: t.type,
                        displayName: t.displayName,
                        description: t.description,
                        category: t.category,
                        source: t.source,
                        template: t.template == null
                            ? null
                            : AgentToolForm(
                                name: t.template!.name,
                                type: t.template!.type,
                                description: t.template!.description,
                                config: t.template!.config,
                                needsApproval: t.template!.needsApproval,
                              ),
                      ),
                  ],
                )
              : widget.kind == DefinitionKind.agent &&
                      _agentWorkspaceMode == AgentWorkspaceMode.basic
                  ? AgentBuilder(
                      controller: _text,
                      id: _id ?? '',
                      loadAgentChoices: () async {
                        final repository = ref.read(repositoryProvider);
                        final definitions = await repository.listDefinitions(
                          DefinitionKind.agent,
                        );
                        // Project names are presentation metadata; keep the agent
                        // picker useful if the project catalogue is temporarily unavailable.
                        final projects =
                            await repository.listProjects().catchError(
                                  (Object _) => <Project>[],
                                );
                        return agentBuilderChoices(
                          definitions,
                          projects,
                          currentProject: ref.read(activeProjectIdProvider),
                        );
                      },
                      loadReusable: () async => [
                        for (final r
                            in await ref.read(reusableToolsProvider.future))
                          ReusableTool(
                            r.source,
                            AgentToolForm(
                              name: r.tool.name,
                              type: r.tool.type,
                              description: r.tool.description,
                              config: r.tool.config,
                              needsApproval: r.tool.needsApproval,
                            ),
                          ),
                      ],
                      loadToolTypes: () async => [
                        for (final t in await ref.read(toolTypesProvider.future))
                          ToolTypeInfo(
                            type: t.type,
                            displayName: t.displayName,
                            description: t.description,
                            category: t.category,
                            source: t.source,
                            template: t.template == null
                                ? null
                                : AgentToolForm(
                                    name: t.template!.name,
                                    type: t.template!.type,
                                    description: t.template!.description,
                                    config: t.template!.config,
                                    needsApproval: t.template!.needsApproval,
                                  ),
                          ),
                      ],
                      loadMcpServers: () async => [
                        for (final server in await ref
                            .read(repositoryProvider)
                            .listMcpServers())
                          McpServerChoice(
                            id: server.id,
                            title: server.title,
                            endpoint: server.endpoint,
                            tools: [
                              for (final tool in server.tools)
                                McpToolChoice(
                                  name: tool.name,
                                  description: tool.description,
                                  arguments: tool.args,
                                  inputSchema: tool.inputSchema,
                                  readOnly: tool.readOnly,
                                  destructive: tool.destructive,
                                ),
                            ],
                          ),
                      ],
                      loadSkillIds: () async => [
                        for (final definition in await ref.read(
                          definitionsProvider(DefinitionKind.skill).future,
                        ))
                          if (definition.isPublished) definition.id,
                      ],
                      loadSkillRequirements: (skillIds) async {
                        final definitions = await ref.read(
                          definitionsProvider(DefinitionKind.skill).future,
                        );
                        final published = {
                          for (final definition in definitions)
                            if (definition.isPublished)
                              definition.id: definition.latestVersion,
                        };
                        final result = <String, List<String>>{};
                        final repository = ref.read(repositoryProvider);
                        for (final id in skillIds) {
                          final version = published[id];
                          if (version == null) continue;
                          try {
                            // Inspect the immutable version actually referenced by an Agent, never an unpublished draft.
                            final stored = await repository.getVersion(
                              DefinitionKind.skill,
                              id,
                              version,
                            );
                            final raw = stored.document['requires'];
                            result[id] = raw is List
                                ? [
                                    for (final entry in raw)
                                      if (entry is Map &&
                                          entry['type'] is String &&
                                          (entry['type'] as String)
                                              .trim()
                                              .isNotEmpty)
                                        (entry['type'] as String).trim(),
                                  ]
                                : <String>[];
                          } catch (_) {
                            // Omit this id so the UI labels its prerequisites as unavailable, not satisfied.
                          }
                        }
                        return result;
                      },
                    )
                  : widget.kind == DefinitionKind.agent &&
                          _agentWorkspaceMode == AgentWorkspaceMode.visual
                      ? AgentCanvas(
                          key: ValueKey('agent-blueprint-$_id'),
                          controller: _text,
                          toolCatalog: _blueprintToolCatalog ??=
                              _loadBlueprintToolCatalog(),
                          skillCatalog: _blueprintSkillCatalog ??=
                              _loadBlueprintSkillCatalog(),
                          onAddTool: _addBlueprintTool,
                          onRemoveTool: _removeBlueprintTool,
                          onUpdateTool: _updateBlueprintTool,
                          onUpdateToolConfig: _updateBlueprintToolConfig,
                          onUpdateAgent: _updateBlueprintAgentBehavior,
                          onUpdateModel: _updateBlueprintLegacyModel,
                          onUpdateRuntime: _updateBlueprintRuntimeLimits,
                          onUpdateGuardrails: _updateBlueprintGuardrails,
                          mcpServers: _blueprintMcpServers ??=
                              _loadBlueprintMcpServers(),
                          onUpdateMcpConfig: _updateBlueprintMcpConfig,
                          loadSavedAgents: _loadBlueprintSavedAgents,
                          onDelegationChanged: _updateBlueprintDelegationAgent,
                          onAddSkill: _addBlueprintSkill,
                          onRemoveSkill: _removeBlueprintSkill,
                        )
                      : widget.kind == DefinitionKind.pipeline && _visualBuilder
                          ? PipelineBuilder(controller: _text)
                          : TextField(
                              controller: _text,
                              expands: true,
                              maxLines: null,
                              minLines: null,
                              textAlignVertical: TextAlignVertical.top,
                              style: const TextStyle(
                                fontFamily: 'monospace',
                                fontSize: 12.5,
                              ),
                              decoration: const InputDecoration(
                                border: OutlineInputBorder(),
                                alignLabelWithHint: true,
                              ),
                            ),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final list = ref.watch(definitionsProvider(widget.kind));
    reportUnsaved(ref, 'definition:${widget.kind.name}', _dirty);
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
                      ? 'Create and arrange agent capabilities in Agent Blueprint, use the guided Basic editor, or edit the canonical definition in Pro.'
                      : widget.kind == DefinitionKind.skill
                          ? 'A skill is reusable know-how: instructions (required) and optional tools. Agents list skills by id; publish a skill before an agent uses it.'
                          : 'JSON editor — the document is validated by the server before it can be published.',
              actions: [
                WdsButton(
                  label: 'New',
                  icon: Icons.add_rounded,
                  onPressed: _new,
                ),
              ],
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
                            icon: const Icon(
                              Icons.arrow_back_rounded,
                              size: 17,
                            ),
                            label: Text(
                              'All ${widget.kind.label.toLowerCase()}',
                            ),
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
