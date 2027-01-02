part of '../agent_builder.dart';

mixin _AgentBuilderTools on _AgentBuilderStateBase {

  Widget _addTools(Map<String, dynamic> doc) {
    void add(AgentToolForm t) {
      final cur = readTools(_doc ?? doc);
      _put(withTools(_doc ?? doc, [...cur, uniqueTool(t, cur)]), rebuild: true);
    }

    return Wrap(
      spacing: 8,
      runSpacing: 4,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        TextButton.icon(
          onPressed: () =>
              add(AgentToolForm(name: _freshToolName(readTools(_doc ?? doc)))),
          icon: const Icon(Icons.add_rounded, size: 18),
          label: const Text('Add tool'),
        ),
        _catalogMenu(add),
        if (widget.loadReusable != null) _reuseButton(add),
      ],
    );
  }

  /// Every tool type the server offers, grouped by category; a type with a template adds a ready-made tool, any other a blank tool of that type.
  Widget _catalogMenu(void Function(AgentToolForm) add) {
    return PopupMenuButton<ToolTypeInfo>(
      key: const ValueKey('tool-catalog'),
      tooltip: 'Add a tool from the catalog of connector types',
      onSelected: (t) => add(t.toTool()),
      itemBuilder: (context) {
        final order = <String>[];
        for (final t in _types) {
          if (!order.contains(t.category)) order.add(t.category);
        }
        return [
          for (final c in order) ...[
            PopupMenuItem<ToolTypeInfo>(
              enabled: false,
              height: 28,
              child: Text(
                c.toUpperCase(),
                style: const TextStyle(
                  fontSize: 10,
                  fontWeight: FontWeight.w700,
                  letterSpacing: 0.6,
                ),
              ),
            ),
            for (final t in _types.where((x) => x.category == c))
              PopupMenuItem<ToolTypeInfo>(
                key: ValueKey('suggest-${t.type}'),
                value: t,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(
                      t.source == 'built-in'
                          ? t.label
                          : '${t.label}  ·  ${t.source}',
                      style: const TextStyle(
                        fontWeight: FontWeight.w600,
                        fontSize: 13,
                      ),
                    ),
                    if (t.description.isNotEmpty)
                      Text(
                        t.description,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 11,
                          color: AppColors.textMutedDark,
                        ),
                      ),
                  ],
                ),
              ),
          ],
        ];
      },
      child: const Padding(
        padding: EdgeInsets.symmetric(horizontal: 8, vertical: 8),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(Icons.auto_awesome_outlined, size: 16),
            SizedBox(width: 6),
            Text('From catalog'),
            Icon(Icons.arrow_drop_down_rounded, size: 18),
          ],
        ),
      ),
    );
  }

  Widget _reuseButton(void Function(AgentToolForm) add) {
    return TextButton.icon(
      key: const ValueKey('reuse-tool'),
      icon: const Icon(Icons.content_copy_rounded, size: 16),
      label: const Text('Reuse existing tool'),
      onPressed: () async {
        List<ReusableTool> found;
        try {
          found = await widget.loadReusable!();
        } catch (_) {
          found = const [];
        }
        if (!mounted) return;
        final picked = await showDialog<ReusableTool>(
          context: context,
          builder: (ctx) => SimpleDialog(
            title: const Text('Reuse a tool'),
            children: [
              if (found.isEmpty)
                const Padding(
                  padding: EdgeInsets.all(16),
                  child: Text('No other agent or skill defines a tool yet.'),
                )
              else
                for (final r in found)
                  SimpleDialogOption(
                    onPressed: () => Navigator.pop(ctx, r),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '${r.tool.name}  (${r.tool.type})',
                          style: const TextStyle(fontWeight: FontWeight.w600),
                        ),
                        Text(
                          r.source,
                          style: const TextStyle(
                            fontSize: 11,
                            color: AppColors.textMutedDark,
                          ),
                        ),
                      ],
                    ),
                  ),
            ],
          ),
        );
        if (picked != null) add(picked.tool);
      },
    );
  }

  AgentPersonaForm _persona({
    String? role,
    String? tone,
    String? language,
    List<String>? boundaries,
  }) {
    final cur = AgentPersonaForm.read(_doc ?? const <String, dynamic>{});
    return AgentPersonaForm(
      role: role ?? cur.role,
      tone: tone ?? cur.tone,
      language: language ?? cur.language,
      boundaries: boundaries ?? cur.boundaries,
    );
  }

  String _freshToolName(List<AgentToolForm> tools) {
    final names = {for (final t in tools) t.name};
    var n = tools.length + 1;
    while (names.contains('tool$n')) {
      n++;
    }
    return 'tool$n';
  }

  Widget _tool(Map<String, dynamic> doc, List<AgentToolForm> tools, int i) {
    final t = tools[i];
    void update(AgentToolForm next, {bool rebuild = false}) {
      final cur = readTools(_doc ?? doc);
      if (i >= cur.length) return;
      final previousName = cur[i].name.trim();
      final nextName = next.name.trim();
      if (nextName != previousName) {
        final normalizedName = nextName.toLowerCase();
        final conflicts =
            normalizedName.isEmpty ||
            cur.asMap().entries.any(
              (entry) =>
                  entry.key != i &&
                  entry.value.name.trim().toLowerCase() == normalizedName,
            );
        if (conflicts) {
          // Do not persist an ambiguous tool identity or approval mapping.
          // Rebuild the field from the canonical draft so the rejected value
          // is not left looking like a saved configuration.
          if (mounted) setState(() => _epoch++);
          return;
        }
      }
      cur[i] = next;
      _put(withTools(_doc ?? doc, cur), rebuild: rebuild);
    }

    final hints = toolHints(t);
    return Card(
      margin: const EdgeInsets.only(bottom: 10),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: _field(
                    'tool$i-name',
                    t.name,
                    'Tool name',
                    (v) => update(
                      AgentToolForm(
                        name: v.trim(),
                        type: t.type,
                        description: t.description,
                        config: t.config,
                        needsApproval: t.needsApproval,
                      ),
                    ),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: _typeField(
                    i,
                    t,
                    (v) => update(
                      AgentToolForm(
                        name: t.name,
                        type: v,
                        description: t.description,
                        config: t.config,
                        needsApproval: t.needsApproval,
                      ),
                    ),
                  ),
                ),
                IconButton(
                  tooltip: 'Remove tool',
                  icon: const Icon(Icons.delete_outline_rounded, size: 18),
                  onPressed: () {
                    final cur = readTools(_doc ?? doc)..removeAt(i);
                    _put(withTools(_doc ?? doc, cur), rebuild: true);
                  },
                ),
              ],
            ),
            _field(
              'tool$i-desc',
              t.description,
              'Description the model sees',
              (v) => update(
                AgentToolForm(
                  name: t.name,
                  type: t.type,
                  description: v,
                  config: t.config,
                  needsApproval: t.needsApproval,
                ),
              ),
            ),
            SwitchListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text(
                'Needs human approval before each call',
                style: TextStyle(fontSize: 13),
              ),
              value: t.needsApproval,
              onChanged: (on) => update(
                AgentToolForm(
                  name: t.name,
                  type: t.type,
                  description: t.description,
                  config: t.config,
                  needsApproval: on,
                ),
                rebuild: true,
              ),
            ),
            if (t.type.trim() == 'agent') _agentSettings(t, update),
            if (t.type.trim() == 'rag-search') _ragSearchSettings(t, update),
            if (t.type.trim() == 'mcp') _mcpSettings(t, update),
            ExpansionTile(
              key: ValueKey('tool$i-advanced-config'),
              tilePadding: EdgeInsets.zero,
              childrenPadding: const EdgeInsets.only(top: 4, bottom: 8),
              title: const Text(
                'Advanced configuration',
                style: TextStyle(fontSize: 12, fontWeight: FontWeight.w600),
              ),
              subtitle: const Text(
                'Connector settings and parameters · JSON',
                style: TextStyle(fontSize: 11),
              ),
              children: [
                _ConfigField(
                  key: ValueKey('tool$i-config-$_epoch'),
                  initial: t.config,
                  onValid: (m) => update(
                    AgentToolForm(
                      name: t.name,
                      type: t.type,
                      description: t.description,
                      config: m,
                      needsApproval: t.needsApproval,
                    ),
                  ),
                ),
              ],
            ),
            for (final h in hints)
              Padding(
                padding: const EdgeInsets.only(top: 4),
                child: Text(
                  h,
                  style: const TextStyle(
                    fontSize: 11,
                    color: AppColors.warning,
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }

  /// Selects a saved agent for the canonical type: agent tool binding.
  /// A missing catalog entry never clears an existing reference.
  Widget _agentSettings(
    AgentToolForm tool,
    void Function(AgentToolForm, {bool rebuild}) update,
  ) {
    final rawId = tool.config['agent'];
    final selectedId = rawId is String && rawId.trim().isNotEmpty
        ? rawId.trim()
        : null;

    void select(AgentBuilderAgentChoice choice) {
      final config = Map<String, dynamic>.from(tool.config)
        ..['agent'] = choice.id;
      update(
        AgentToolForm(
          name: tool.name,
          type: tool.type,
          description: tool.description,
          config: config,
          needsApproval: tool.needsApproval,
        ),
        rebuild: true,
      );
    }

    return Card(
      key: ValueKey('agent-tool-settings-' + tool.name),
      margin: const EdgeInsets.only(top: 8, bottom: 8),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Row(
              children: [
                Icon(Icons.account_tree_outlined, size: 17),
                SizedBox(width: 7),
                Text(
                  'Call another saved agent',
                  style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700),
                ),
              ],
            ),
            const SizedBox(height: 4),
            const Text(
              'The selected agent is invoked as a tool, not as a workflow sequence or shared-memory relationship.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
            ),
            const SizedBox(height: 10),
            if (selectedId == null)
              const Text('Choose the agent this tool should call.')
            else
              Text(
                'Configured agent ID: ' + selectedId,
                key: const ValueKey('agent-tool-selected-id'),
              ),
            if (_agentChoicesFuture == null)
              const Padding(
                padding: EdgeInsets.only(top: 8),
                child: Text(
                  'Saved-agent discovery is not connected in this host. The reference is preserved; configure config.agent in Advanced configuration.',
                  style: TextStyle(fontSize: 11, color: AppColors.warning),
                ),
              )
            else
              FutureBuilder<List<AgentBuilderAgentChoice>>(
                future: _agentChoicesFuture,
                builder: (context, snapshot) {
                  if (snapshot.connectionState == ConnectionState.waiting) {
                    return const Padding(
                      padding: EdgeInsets.symmetric(vertical: 8),
                      child: LinearProgressIndicator(minHeight: 2),
                    );
                  }
                  if (snapshot.hasError) {
                    return const Padding(
                      padding: EdgeInsets.only(top: 8),
                      child: Text(
                        'Could not load saved agents. Your existing reference is unchanged.',
                        key: ValueKey('agent-tool-catalog-error'),
                        style: TextStyle(
                          fontSize: 11,
                          color: AppColors.warning,
                        ),
                      ),
                    );
                  }
                  final available =
                      (snapshot.data ?? const <AgentBuilderAgentChoice>[])
                          .where((choice) => choice.id != widget.id)
                          .toList();
                  final exists = available.any(
                    (choice) => choice.id == selectedId,
                  );
                  return Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      if (selectedId != null && !exists)
                        const Padding(
                          padding: EdgeInsets.only(bottom: 8),
                          child: Text(
                            'This saved-agent reference is not in the available catalog. It has been kept unchanged; server validation is authoritative.',
                            key: ValueKey('agent-tool-unavailable'),
                            style: TextStyle(
                              fontSize: 11,
                              color: AppColors.warning,
                            ),
                          ),
                        ),
                      OutlinedButton.icon(
                        key: const ValueKey('agent-tool-agent-picker'),
                        onPressed: available.isEmpty
                            ? null
                            : () async {
                                final picked = await _chooseSavedAgent(
                                  available,
                                );
                                if (picked != null) select(picked);
                              },
                        icon: const Icon(Icons.search, size: 16),
                        label: Text(
                          selectedId == null
                              ? 'Choose saved agent'
                              : 'Change saved agent',
                        ),
                      ),
                      if (available.isEmpty)
                        const Text(
                          'No other saved agents are available in this workspace.',
                          style: TextStyle(
                            fontSize: 11,
                            color: AppColors.textMutedDark,
                          ),
                        ),
                    ],
                  );
                },
              ),
            const Padding(
              padding: EdgeInsets.only(top: 8),
              child: Text(
                'Availability in this list does not prove that the selected release target supports delegation.',
                style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Future<AgentBuilderAgentChoice?> _chooseSavedAgent(
    List<AgentBuilderAgentChoice> choices,
  ) {
    return showDialog<AgentBuilderAgentChoice>(
      context: context,
      builder: (dialogContext) {
        var query = '';
        return StatefulBuilder(
          builder: (context, setDialogState) {
            final normalized = query.trim().toLowerCase();
            final filtered = choices.where((choice) {
              final haystack = [
                choice.name,
                choice.id,
                choice.projectName ?? '',
                choice.projectId ?? '',
              ].join(' ').toLowerCase();
              return normalized.isEmpty || haystack.contains(normalized);
            }).toList();
            return AlertDialog(
              title: const Text('Choose a saved agent'),
              content: SizedBox(
                width: 440,
                height: 420,
                child: Column(
                  children: [
                    TextField(
                      key: const ValueKey('agent-tool-agent-search'),
                      autofocus: true,
                      decoration: const InputDecoration(
                        prefixIcon: Icon(Icons.search),
                        hintText: 'Search by name, ID or project',
                        border: OutlineInputBorder(),
                      ),
                      onChanged: (value) => setDialogState(() => query = value),
                    ),
                    const SizedBox(height: 8),
                    Expanded(
                      child: filtered.isEmpty
                          ? Center(
                              child: Text(
                                normalized.isEmpty
                                    ? 'No saved agents are available.'
                                    : 'No agents match "' + query + '".',
                              ),
                            )
                          : ListView.builder(
                              itemCount: filtered.length,
                              itemBuilder: (context, index) {
                                final choice = filtered[index];
                                return ListTile(
                                  key: ValueKey(
                                    'agent-tool-choice-' + choice.id,
                                  ),
                                  leading: const Icon(Icons.smart_toy_outlined),
                                  title: Text(choice.name),
                                  subtitle: Text(
                                    [
                                      if (choice.projectName != null)
                                        choice.projectName!,
                                      'ID: ' + choice.id,
                                    ].join(' · '),
                                  ),
                                  onTap: () =>
                                      Navigator.pop(dialogContext, choice),
                                );
                              },
                            ),
                    ),
                  ],
                ),
              ),
              actions: [
                TextButton(
                  onPressed: () => Navigator.pop(dialogContext),
                  child: const Text('Cancel'),
                ),
              ],
            );
          },
        );
      },
    );
  }

  /// Guided settings for the documented rag-search connector contract. Unknown config/retrieval keys survive edits.
  Widget _ragSearchSettings(
    AgentToolForm tool,
    void Function(AgentToolForm, {bool rebuild}) update,
  ) {
    final retrieval = tool.config['retrieval'] is Map
        ? Map<String, dynamic>.from(tool.config['retrieval'] as Map)
        : <String, dynamic>{};
    final method = retrieval['method'] is String
        ? retrieval['method'] as String
        : 'bm25';
    final topK = retrieval['topK'] ?? 5;

    void changeConfig({
      String? knowledge,
      String? retrievalMethod,
      String? topKText,
    }) {
      final config = Map<String, dynamic>.from(tool.config);
      if (knowledge != null) {
        if (knowledge.trim().isEmpty) {
          config.remove('knowledge');
        } else {
          config['knowledge'] = knowledge.trim();
        }
      }
      if (retrievalMethod != null || topKText != null) {
        final next = Map<String, dynamic>.from(retrieval);
        if (retrievalMethod != null) next['method'] = retrievalMethod;
        if (topKText != null) {
          final parsed = int.tryParse(topKText.trim());
          if (parsed == null) {
            next.remove('topK');
          } else {
            next['topK'] = parsed.clamp(1, 50);
          }
        }
        if (next.isEmpty) {
          config.remove('retrieval');
        } else {
          config['retrieval'] = next;
        }
      }
      update(
        AgentToolForm(
          name: tool.name,
          type: tool.type,
          description: tool.description,
          config: config,
          needsApproval: tool.needsApproval,
        ),
      );
    }

    return Card(
      key: ValueKey('rag-search-settings-${tool.name}'),
      margin: const EdgeInsets.only(top: 8, bottom: 8),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Row(
              children: [
                Icon(Icons.library_books_outlined, size: 17),
                SizedBox(width: 7),
                Text(
                  'Knowledge retrieval',
                  style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700),
                ),
              ],
            ),
            const SizedBox(height: 4),
            const Text(
              'Searches documents already ingested into this knowledge base. It does not upload or ingest files.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
            ),
            const SizedBox(height: 10),
            _field(
              'rag-${tool.name}-knowledge',
              tool.config['knowledge'],
              'Knowledge base name',
              (v) => changeConfig(knowledge: v),
            ),
            DropdownButtonFormField<String>(
              key: ValueKey('rag-${tool.name}-method'),
              value: const ['bm25', 'vector', 'hybrid'].contains(method)
                  ? method
                  : 'bm25',
              decoration: const InputDecoration(
                labelText: 'Retrieval method',
                isDense: true,
                border: OutlineInputBorder(),
              ),
              items: const [
                DropdownMenuItem(
                  value: 'bm25',
                  child: Text('BM25 · keyword search'),
                ),
                DropdownMenuItem(
                  value: 'vector',
                  child: Text('Vector · semantic search'),
                ),
                DropdownMenuItem(
                  value: 'hybrid',
                  child: Text('Hybrid · keyword + semantic'),
                ),
              ],
              onChanged: (v) {
                if (v != null) changeConfig(retrievalMethod: v);
              },
            ),
            const SizedBox(height: 8),
            _field(
              'rag-${tool.name}-topk',
              topK,
              'Maximum passages (1–50)',
              (v) => changeConfig(topKText: v),
              number: true,
            ),
            const Text(
              'Vector and hybrid retrieval require an embedder configured when documents are ingested. The server validates the knowledge base at run time.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
            ),
          ],
        ),
      ),
    );
  }

  /// Guided settings for the documented MCP client connector contract. Secrets and less common mappings stay in advanced JSON.

  /// The connector type with the built-in types as suggestions; any other type name is still accepted.
  Widget _typeField(int i, AgentToolForm t, void Function(String) onChanged) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Autocomplete<String>(
        key: ValueKey('tool$i-type-$_epoch'),
        initialValue: TextEditingValue(text: t.type),
        optionsBuilder: (v) =>
            [for (final t in _types) t.type]
                .where((c) => c.contains(v.text.trim().toLowerCase())),
        onSelected: onChanged,
        fieldViewBuilder: (context, controller, focus, onSubmit) => TextField(
          controller: controller,
          focusNode: focus,
          decoration: const InputDecoration(
            labelText: 'Connector type (http, mcp, ...)',
            isDense: true,
            border: OutlineInputBorder(),
          ),
          onChanged: onChanged,
        ),
      ),
    );
  }

  /// Less frequently changed execution limits stay available without dominating the first-run form.
}
