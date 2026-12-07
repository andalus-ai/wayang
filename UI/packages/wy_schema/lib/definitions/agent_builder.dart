import 'dart:convert';

import 'package:material_ui/material_ui.dart';

const _json = JsonEncoder.withIndent('  ');

/// Compares JSON schemas structurally while ignoring object-key order.
bool mcpInputSchemaMatches(
    Map<String, dynamic> configured, Map<String, dynamic> imported) {
  Object? canonicalize(Object? value) {
    if (value is Map) {
      final keys = value.keys.map((key) => key.toString()).toList()..sort();
      return <String, dynamic>{
        for (final key in keys) key: canonicalize(value[key]),
      };
    }
    if (value is List) return value.map(canonicalize).toList();
    return value;
  }

  return jsonEncode(canonicalize(configured)) ==
      jsonEncode(canonicalize(imported));
}

/// A Wayang-managed MCP endpoint offered as a convenience when authoring an agent.
/// This is endpoint metadata only; it does not imply connectivity or authorization.
class McpToolChoice {
  const McpToolChoice({
    required this.name,
    required this.description,
    required this.arguments,
    this.inputSchema = const {},
    required this.readOnly,
    required this.destructive,
  });
  final String name;
  final String description;
  final List<String> arguments;
  final Map<String, dynamic> inputSchema;
  final bool readOnly;
  final bool destructive;
}

/// A saved Wayang MCP endpoint and its imported tools-list metadata.
/// Metadata is for authoring assistance, not proof of reachability or permission.
class McpServerChoice {
  const McpServerChoice({
    required this.id,
    required this.title,
    required this.endpoint,
    this.tools = const [],
  });
  final String id;
  final String title;
  final String endpoint;
  final List<McpToolChoice> tools;
}

/// Form view of an agent definition. The JSON text stays the source of truth: every edit rewrites it (unknown keys are kept), and a change made
/// elsewhere (opening another agent, the JSON view) is picked up. The server validates; the hints here only come earlier.
class AgentBuilder extends StatefulWidget {
  const AgentBuilder(
      {super.key,
      required this.controller,
      this.skill = false,
      this.id = '',
      this.loadReusable,
      this.loadSkillIds,
      this.loadSkillRequirements,
      this.loadToolTypes,
      this.loadMcpServers});
  final TextEditingController controller;

  /// Edit a skill (name, markdown instructions, tools) instead of an agent.
  final bool skill;
  final String id;

  /// Tools other agents and skills already define, offered for reuse; null hides the button.
  final Future<List<ReusableTool>> Function()? loadReusable;

  /// The tool types the server offers; null (or a failure) falls back to the types this Studio knows.
  final Future<List<ToolTypeInfo>> Function()? loadToolTypes;

  /// Saved Wayang MCP endpoints, offered as URL shortcuts; null keeps manual entry only.
  final Future<List<McpServerChoice>> Function()? loadMcpServers;

  /// Ids of the skills that exist, offered as one-tap suggestions in the agent form; null hides them.
  final Future<List<String>> Function()? loadSkillIds;

  /// Requirements from immutable published versions of selected skills, keyed by skill id.
  /// Missing keys mean metadata could not be inspected; an empty list means no prerequisites.
  final Future<Map<String, List<String>>> Function(List<String> skillIds)? loadSkillRequirements;

  @override
  State<AgentBuilder> createState() => _AgentBuilderState();
}

class _AgentBuilderState extends State<AgentBuilder> {
  String? _written;
  int _epoch = 0;
  List<ToolTypeInfo> _types = fallbackToolTypes();
  String? _requirementsCacheKey;
  Future<Map<String, List<String>>>? _requirementsCache;
  Future<List<McpServerChoice>>? _mcpServersFuture;

  @override
  void initState() {
    super.initState();
    widget.controller.addListener(_onController);
    _mcpServersFuture = widget.loadMcpServers?.call();
    final load = widget.loadToolTypes;
    if (load != null) {
      load().then((v) {
        if (mounted && v.isNotEmpty) setState(() => _types = v);
      }).catchError((Object _) {});
    }
  }

  @override
  void didUpdateWidget(covariant AgentBuilder oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.controller != widget.controller) {
      oldWidget.controller.removeListener(_onController);
      widget.controller.addListener(_onController);
      _epoch++;
    }
  }

  @override
  void dispose() {
    widget.controller.removeListener(_onController);
    super.dispose();
  }

  void _onController() {
    if (!mounted) return;
    if (widget.controller.text != _written) {
      // changed from outside the form: rebuild every field from the new text
      setState(() => _epoch++);
    }
  }

  Map<String, dynamic>? get _doc => tryParseJsonObject(widget.controller.text);

  void _put(Map<String, dynamic> doc, {bool rebuild = false}) {
    final text = _json.convert(doc);
    _written = text;
    widget.controller.text = text;
    if (mounted) {
      setState(() {
        if (rebuild) _epoch++;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final doc = _doc;
    if (doc == null) {
      return const Center(
          child: Text(
              'The JSON is not an object. Fix it in the JSON view, then come back.'));
    }
    if (widget.skill) return _skillView(doc);
    final persona = AgentPersonaForm.read(doc);
    final guard = AgentGuardrailsForm.read(doc);
    final tools = readTools(doc);
    final system =
        doc['systemPrompt'] is String ? doc['systemPrompt'] as String : '';
    return ListView(
      children: [
        _section('Basics'),
        _field('model', doc['model'], 'Model (e.g. openai/gpt-4o)',
            (v) => _put(withText(_doc ?? doc, 'model', v))),
        _field('name', doc['name'], 'Name',
            (v) => _put(withText(_doc ?? doc, 'name', v))),
        _section('Persona'),
        _field('role', persona.role, 'Role',
            (v) => _put(withPersona(_doc ?? doc, _persona(role: v)))),
        _field('tone', persona.tone, 'Tone',
            (v) => _put(withPersona(_doc ?? doc, _persona(tone: v)))),
        _field('language', persona.language, 'Reply language',
            (v) => _put(withPersona(_doc ?? doc, _persona(language: v)))),
        _field(
            'boundaries',
            persona.boundaries.join('\n'),
            'Boundaries, one per line (never do these)',
            (v) => _put(
                withPersona(_doc ?? doc, _persona(boundaries: v.split('\n')))),
            lines: 3),
        _section('Instructions'),
        _field(
            'systemPrompt',
            system,
            'System prompt ({{ variable }} placeholders allowed)',
            (v) => _put(withText(_doc ?? doc, 'systemPrompt', v)),
            lines: 5),
        _field(
            'inputTemplate',
            doc['inputTemplate'],
            'Input template (default {{ input }})',
            (v) => _put(withText(_doc ?? doc, 'inputTemplate', v)),
            lines: 2),
        _preview(persona.compose(system)),
        _runtimeLimits(doc),
        _section('Guardrails (enforced on what the agent returns)'),
        Wrap(spacing: 8, children: [
          for (final k in agentRedactKinds)
            FilterChip(
              label: Text('Redact $k'),
              selected: guard.redact.contains(k),
              onSelected: (on) {
                final cur = AgentGuardrailsForm.read(_doc ?? doc);
                final next = [
                  for (final r in cur.redact)
                    if (r != k) r,
                  if (on) k
                ];
                _put(
                    withGuardrails(
                        _doc ?? doc,
                        AgentGuardrailsForm(
                            maxOutputChars: cur.maxOutputChars,
                            redact: next,
                            blockedTerms: cur.blockedTerms)),
                    rebuild: true);
              },
            ),
        ]),
        _field('maxOutputChars', guard.maxOutputChars,
            'Max output characters (1-100000, empty = no cap)', (v) {
          final cur = AgentGuardrailsForm.read(_doc ?? doc);
          final n = int.tryParse(v.trim());
          _put(withGuardrails(
              _doc ?? doc,
              AgentGuardrailsForm(
                  maxOutputChars: n,
                  redact: cur.redact,
                  blockedTerms: cur.blockedTerms)));
        }, number: true),
        _field('blockedTerms', guard.blockedTerms.join('\n'),
            'Blocked terms, one per line (the whole answer is withheld if one appears)',
            (v) {
          final cur = AgentGuardrailsForm.read(_doc ?? doc);
          _put(withGuardrails(
              _doc ?? doc,
              AgentGuardrailsForm(
                  maxOutputChars: cur.maxOutputChars,
                  redact: cur.redact,
                  blockedTerms: v.split('\n'))));
        }, lines: 2),
        const Padding(
          padding: EdgeInsets.only(top: 4),
          child: Text(
              'Redaction is best effort. Guardrails do not filter the prompt or tool calls; tools that need approval are set below.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        ),
        _section(
            'Skills (published skill ids, one per line; added to the instructions and tools)'),
        _field('skills', readSkills(doc).join('\n'), 'Skill ids',
            (v) => _put(withSkills(_doc ?? doc, v.split('\n'))),
            lines: 2),
        _skillSuggestions(doc),
        _skillCompatibility(doc),
        _section('Tools'),
        for (var i = 0; i < tools.length; i++) _tool(doc, tools, i),
        _addTools(doc),
        const SizedBox(height: 24),
      ],
    );
  }

  Widget _skillView(Map<String, dynamic> doc) {
    final tools = readTools(doc);
    final ins =
        doc['instructions'] is String ? doc['instructions'] as String : '';
    final hints = skillHints(doc);
    return ListView(
      children: [
        _section('Basics'),
        _field(
            'name',
            doc['name'],
            'Name (shown in the prompt as "Skill: name")',
            (v) => _put(withText(_doc ?? doc, 'name', v))),
        _section('Instructions'),
        Padding(
          padding: const EdgeInsets.only(bottom: 8),
          child: TextFormField(
            key: ValueKey('instructions-$_epoch'),
            initialValue: ins,
            minLines: 12,
            maxLines: 30,
            style: const TextStyle(fontFamily: 'monospace', fontSize: 13),
            decoration: InputDecoration(
              labelText:
                  'Instructions (plain text or Markdown, appended to the agent\'s system prompt)',
              helperText: '${ins.length} / $maxSkillInstructions characters',
              alignLabelWithHint: true,
              isDense: true,
              border: const OutlineInputBorder(),
            ),
            onChanged: (v) => _put(withText(_doc ?? doc, 'instructions', v)),
          ),
        ),
        for (final h in hints)
          Padding(
              padding: const EdgeInsets.only(bottom: 4),
              child: Text(h,
                  style:
                      const TextStyle(fontSize: 11, color: AppColors.warning))),
        _preview(skillPreview(doc, widget.id)),
        _section('Needs (connector types, one per line)'),
        const Padding(
          padding: EdgeInsets.only(bottom: 8),
          child: Text(
              'Tools this skill expects the agent to have, e.g. slack. It does not add or authorise them: an agent that lists this skill without such a tool fails validation.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        ),
        _skillRequirements(doc),
        _section('Tools this skill gives the agent'),
        const Padding(
          padding: EdgeInsets.only(bottom: 8),
          child: Text(
              'Tool names must not clash with the agent\'s own or another skill\'s. Tools that need approval are run only after a person approves.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        ),
        for (var i = 0; i < tools.length; i++) _tool(doc, tools, i),
        _addTools(doc),
        const SizedBox(height: 24),
      ],
    );
  }

  /// Connector-type requirements are discoverable from the same server catalog used by tool authoring.
  /// They describe prerequisites only; they never grant a tool or connection.
  Widget _skillRequirements(Map<String, dynamic> doc) {
    final required = readRequires(_doc ?? doc);
    final catalog = _types.map((t) => t.type).toSet().toList()..sort();
    final available =
        catalog.where((type) => !required.contains(type)).toList();
    void write(List<String> next) =>
        _put(withRequires(_doc ?? doc, next), rebuild: true);
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Wrap(spacing: 8, runSpacing: 4, children: [
        for (final type in required)
          InputChip(
            key: ValueKey('skill-requirement-$type'),
            avatar: Icon(
                catalog.contains(type)
                    ? Icons.extension_outlined
                    : Icons.warning_amber_rounded,
                size: 14,
                color: catalog.contains(type)
                    ? AppColors.primaryBright
                    : AppColors.warning),
            label: Text(type),
            tooltip: catalog.contains(type)
                ? 'Required connector type'
                : 'Not present in the current connector catalog',
            onDeleted: () => write(required.where((x) => x != type).toList()),
          ),
      ]),
      if (available.isNotEmpty) ...[
        const SizedBox(height: 8),
        const Text('Add a requirement from the connector catalog',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        const SizedBox(height: 4),
        Wrap(spacing: 6, runSpacing: 4, children: [
          for (final type in available)
            ActionChip(
                key: ValueKey('add-skill-requirement-$type'),
                label: Text(type),
                onPressed: () => write([...required, type])),
        ]),
      ] else if (catalog.isEmpty)
        const Text(
            'Connector catalog is unavailable. You can still edit requirements in JSON; existing requirements are retained.',
            style: TextStyle(fontSize: 11, color: AppColors.warning)),
      const Padding(
          padding: EdgeInsets.only(top: 8),
          child: Text(
              'Requirements are connector-type prerequisites only. They do not add tools, select a connection, or grant authorization. The agent must explicitly bind matching tools; server validation remains authoritative.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark))),
    ]);
  }

  Widget _skillSuggestions(Map<String, dynamic> doc) {
    final selected = readSkills(_doc ?? doc);
    final loader = widget.loadSkillIds;
    if (loader == null) {
      if (selected.isEmpty) {
        return const Text(
            'Add published skill ids to attach reusable instructions and tools.',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark));
      }
      return _selectedSkillChips(doc, selected, unavailable: const {});
    }
    return FutureBuilder<List<String>>(
      key: ValueKey('skill-suggestions-$_epoch'),
      future: loader(),
      builder: (context, snap) {
        final chosen = readSkills(_doc ?? doc);
        final published = snap.data?.toSet() ?? <String>{};
        final unavailable = snap.hasData
            ? chosen.where((id) => !published.contains(id)).toSet()
            : <String>{};
        final available = snap.hasData
            ? [
                for (final id in published)
                  if (!chosen.contains(id)) id
              ]
            : <String>[];
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (chosen.isNotEmpty) ...[
              _selectedSkillChips(doc, chosen, unavailable: unavailable),
              const SizedBox(height: 8),
            ],
            if (snap.connectionState == ConnectionState.waiting)
              const Padding(
                padding: EdgeInsets.symmetric(vertical: 6),
                child: LinearProgressIndicator(minHeight: 2),
              )
            else if (snap.hasError)
              const Text(
                  'Could not load the published skill catalog. Existing references are unchanged.',
                  style: TextStyle(fontSize: 11, color: AppColors.warning))
            else if (snap.hasData && available.isNotEmpty) ...[
              const Text('Available published skills',
                  style: TextStyle(fontSize: 11, fontWeight: FontWeight.w600)),
              const SizedBox(height: 6),
              Wrap(
                spacing: 8,
                runSpacing: 4,
                children: [
                  for (final id in available)
                    ActionChip(
                      key: ValueKey('skill-$id'),
                      avatar: const Icon(Icons.menu_book_outlined, size: 14),
                      label: Text(id),
                      onPressed: () => _put(
                          withSkills(
                              _doc ?? doc, [...readSkills(_doc ?? doc), id]),
                          rebuild: true),
                    ),
                ],
              ),
            ] else if (snap.hasData && chosen.isEmpty)
              const Text('No published skills available yet.',
                  style:
                      TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
          ],
        );
      },
    );
  }

  Future<Map<String, List<String>>> _requirementsFor(List<String> ids) {
    final key = ids.join('\\u0000');
    if (_requirementsCache == null || _requirementsCacheKey != key) {
      _requirementsCacheKey = key;
      _requirementsCache = widget.loadSkillRequirements!(List<String>.unmodifiable(ids));
    }
    return _requirementsCache!;
  }

  /// Advisory comparison of published Skill prerequisites with the Agent's own configured tool types.
  /// This does not prove a connection is reachable or authorized; server validation remains authoritative.
  Widget _skillCompatibility(Map<String, dynamic> doc) {
    final selected = readSkills(_doc ?? doc);
    final loader = widget.loadSkillRequirements;
    if (loader == null || selected.isEmpty) return const SizedBox.shrink();

    return FutureBuilder<Map<String, List<String>>>(
      key: ValueKey('skill-compatibility-${selected.join('|')}'),
      future: _requirementsFor(selected),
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
              'Skill prerequisites could not be inspected. Existing selections are unchanged; validate with the server before publishing.',
              style: TextStyle(fontSize: 11, color: AppColors.warning),
            ),
          );
        }
        final metadata = snapshot.data ?? const <String, List<String>>{};
        final configuredTypes = readTools(_doc ?? doc)
            .map((tool) => tool.type.trim())
            .where((type) => type.isNotEmpty)
            .toSet();
        return Padding(
          padding: const EdgeInsets.only(top: 8),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _section('Skill compatibility'),
              const Text(
                'Compares each published Skill prerequisite with connector types configured on this Agent.',
                style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
              ),
              const SizedBox(height: 8),
              for (final id in selected) ...[
                if (!metadata.containsKey(id))
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Row(
                      children: [
                        const Icon(Icons.help_outline_rounded, size: 16, color: AppColors.warning),
                        const SizedBox(width: 6),
                        Expanded(child: Text('$id · prerequisites unavailable', style: const TextStyle(fontSize: 12))),
                      ],
                    ),
                  )
                else if (metadata[id]!.isEmpty)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Row(
                      children: [
                        const Icon(Icons.check_circle_outline_rounded, size: 16, color: Colors.green),
                        const SizedBox(width: 6),
                        Expanded(child: Text('$id · no connector prerequisites', style: const TextStyle(fontSize: 12))),
                      ],
                    ),
                  )
                else
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(id, style: const TextStyle(fontSize: 12, fontWeight: FontWeight.w600)),
                        const SizedBox(height: 4),
                        Wrap(
                          spacing: 6,
                          runSpacing: 4,
                          children: [
                            for (final type in metadata[id]!)
                              Chip(
                                avatar: Icon(
                                  configuredTypes.contains(type) ? Icons.check_circle_outline_rounded : Icons.warning_amber_rounded,
                                  size: 14,
                                  color: configuredTypes.contains(type) ? Colors.green : AppColors.warning,
                                ),
                                label: Text(configuredTypes.contains(type) ? '$type · configured' : '$type · missing'),
                                visualDensity: VisualDensity.compact,
                              ),
                          ],
                        ),
                      ],
                    ),
                  ),
              ],
              const Padding(
                padding: EdgeInsets.only(top: 2),
                child: Text(
                  'Configured means a matching tool type exists in this Agent definition; it does not confirm connectivity, credentials or authorization. Server validation is authoritative.',
                  style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _selectedSkillChips(Map<String, dynamic> doc, List<String> selected,
      {required Set<String> unavailable}) {
    return Wrap(
      spacing: 8,
      runSpacing: 4,
      children: [
        for (final id in selected)
          InputChip(
            key: ValueKey('selected-skill-$id'),
            avatar: Icon(
                unavailable.contains(id)
                    ? Icons.warning_amber_rounded
                    : Icons.menu_book_outlined,
                size: 14,
                color: unavailable.contains(id)
                    ? AppColors.warning
                    : AppColors.primaryBright),
            label: Text(id),
            tooltip: unavailable.contains(id)
                ? 'This skill is not in the published skill catalog'
                : 'Selected skill',
            onDeleted: () => _put(
                withSkills(_doc ?? doc,
                    readSkills(_doc ?? doc).where((x) => x != id).toList()),
                rebuild: true),
          ),
      ],
    );
  }

  /// Add a blank tool, a ready-made suggestion, or a tool another agent or skill already defines.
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
              child: Text(c.toUpperCase(),
                  style: const TextStyle(
                      fontSize: 10,
                      fontWeight: FontWeight.w700,
                      letterSpacing: 0.6)),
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
                              fontWeight: FontWeight.w600, fontSize: 13)),
                      if (t.description.isNotEmpty)
                        Text(t.description,
                            maxLines: 2,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                                fontSize: 11, color: AppColors.textMutedDark)),
                    ]),
              ),
          ],
        ];
      },
      child: const Padding(
        padding: EdgeInsets.symmetric(horizontal: 8, vertical: 8),
        child: Row(mainAxisSize: MainAxisSize.min, children: [
          Icon(Icons.auto_awesome_outlined, size: 16),
          SizedBox(width: 6),
          Text('From catalog'),
          Icon(Icons.arrow_drop_down_rounded, size: 18),
        ]),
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
                    child: Text('No other agent or skill defines a tool yet.'))
              else
                for (final r in found)
                  SimpleDialogOption(
                    onPressed: () => Navigator.pop(ctx, r),
                    child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text('${r.tool.name}  (${r.tool.type})',
                              style:
                                  const TextStyle(fontWeight: FontWeight.w600)),
                          Text(r.source,
                              style: const TextStyle(
                                  fontSize: 11,
                                  color: AppColors.textMutedDark)),
                        ]),
                  ),
            ],
          ),
        );
        if (picked != null) add(picked.tool);
      },
    );
  }

  AgentPersonaForm _persona(
      {String? role,
      String? tone,
      String? language,
      List<String>? boundaries}) {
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
      cur[i] = next;
      _put(withTools(_doc ?? doc, cur), rebuild: rebuild);
    }

    final hints = toolHints(t);
    return Card(
      margin: const EdgeInsets.only(bottom: 10),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Row(children: [
            Expanded(
                child: _field(
                    'tool$i-name',
                    t.name,
                    'Tool name',
                    (v) => update(AgentToolForm(
                        name: v.trim(),
                        type: t.type,
                        description: t.description,
                        config: t.config,
                        needsApproval: t.needsApproval)))),
            const SizedBox(width: 12),
            Expanded(
                child: _typeField(
                    i,
                    t,
                    (v) => update(AgentToolForm(
                        name: t.name,
                        type: v,
                        description: t.description,
                        config: t.config,
                        needsApproval: t.needsApproval)))),
            IconButton(
              tooltip: 'Remove tool',
              icon: const Icon(Icons.delete_outline_rounded, size: 18),
              onPressed: () {
                final cur = readTools(_doc ?? doc)..removeAt(i);
                _put(withTools(_doc ?? doc, cur), rebuild: true);
              },
            ),
          ]),
          _field(
              'tool$i-desc',
              t.description,
              'Description the model sees',
              (v) => update(AgentToolForm(
                  name: t.name,
                  type: t.type,
                  description: v,
                  config: t.config,
                  needsApproval: t.needsApproval))),
          SwitchListTile(
            dense: true,
            contentPadding: EdgeInsets.zero,
            title: const Text('Needs human approval before each call',
                style: TextStyle(fontSize: 13)),
            value: t.needsApproval,
            onChanged: (on) => update(
                AgentToolForm(
                    name: t.name,
                    type: t.type,
                    description: t.description,
                    config: t.config,
                    needsApproval: on),
                rebuild: true),
          ),
          if (t.type.trim() == 'rag-search') _ragSearchSettings(t, update),
          if (t.type.trim() == 'mcp') _mcpSettings(t, update),
          ExpansionTile(
            key: ValueKey('tool$i-advanced-config'),
            tilePadding: EdgeInsets.zero,
            childrenPadding: const EdgeInsets.only(top: 4, bottom: 8),
            title: const Text('Advanced configuration',
                style: TextStyle(fontSize: 12, fontWeight: FontWeight.w600)),
            subtitle: const Text('Connector settings and parameters · JSON',
                style: TextStyle(fontSize: 11)),
            children: [
              _ConfigField(
                key: ValueKey('tool$i-config-$_epoch'),
                initial: t.config,
                onValid: (m) => update(AgentToolForm(
                    name: t.name,
                    type: t.type,
                    description: t.description,
                    config: m,
                    needsApproval: t.needsApproval)),
              ),
            ],
          ),
          for (final h in hints)
            Padding(
                padding: const EdgeInsets.only(top: 4),
                child: Text(h,
                    style: const TextStyle(
                        fontSize: 11, color: AppColors.warning))),
        ]),
      ),
    );
  }

  /// Guided settings for the documented rag-search connector contract. Unknown config/retrieval keys survive edits.
  Widget _ragSearchSettings(
      AgentToolForm tool, void Function(AgentToolForm, {bool rebuild}) update) {
    final retrieval = tool.config['retrieval'] is Map
        ? Map<String, dynamic>.from(tool.config['retrieval'] as Map)
        : <String, dynamic>{};
    final method =
        retrieval['method'] is String ? retrieval['method'] as String : 'bm25';
    final topK = retrieval['topK'] ?? 5;

    void changeConfig(
        {String? knowledge, String? retrievalMethod, String? topKText}) {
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
      update(AgentToolForm(
          name: tool.name,
          type: tool.type,
          description: tool.description,
          config: config,
          needsApproval: tool.needsApproval));
    }

    return Card(
      key: ValueKey('rag-search-settings-${tool.name}'),
      margin: const EdgeInsets.only(top: 8, bottom: 8),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          const Row(children: [
            Icon(Icons.library_books_outlined, size: 17),
            SizedBox(width: 7),
            Text('Knowledge retrieval',
                style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700)),
          ]),
          const SizedBox(height: 4),
          const Text(
              'Searches documents already ingested into this knowledge base. It does not upload or ingest files.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
          const SizedBox(height: 10),
          _field('rag-${tool.name}-knowledge', tool.config['knowledge'],
              'Knowledge base name', (v) => changeConfig(knowledge: v)),
          DropdownButtonFormField<String>(
            key: ValueKey('rag-${tool.name}-method'),
            value: const ['bm25', 'vector', 'hybrid'].contains(method)
                ? method
                : 'bm25',
            decoration: const InputDecoration(
                labelText: 'Retrieval method',
                isDense: true,
                border: OutlineInputBorder()),
            items: const [
              DropdownMenuItem(
                  value: 'bm25', child: Text('BM25 · keyword search')),
              DropdownMenuItem(
                  value: 'vector', child: Text('Vector · semantic search')),
              DropdownMenuItem(
                  value: 'hybrid', child: Text('Hybrid · keyword + semantic')),
            ],
            onChanged: (v) {
              if (v != null) changeConfig(retrievalMethod: v);
            },
          ),
          const SizedBox(height: 8),
          _field('rag-${tool.name}-topk', topK, 'Maximum passages (1–50)',
              (v) => changeConfig(topKText: v),
              number: true),
          const Text(
              'Vector and hybrid retrieval require an embedder configured when documents are ingested. The server validates the knowledge base at run time.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        ]),
      ),
    );
  }

  /// Guided settings for the documented MCP client connector contract. Secrets and less common mappings stay in advanced JSON.
  Widget _mcpSettings(
      AgentToolForm tool, void Function(AgentToolForm, {bool rebuild}) update) {
    final operation = tool.config['operation'] is String
        ? tool.config['operation'] as String
        : 'callTool';
    final failOnError = tool.config['failOnToolError'] != false;

    void changeConfig(
        {String? url,
        String? selectedOperation,
        String? toolName,
        Map<String, dynamic>? inputSchema,
        bool? fail}) {
      final config = Map<String, dynamic>.from(tool.config);
      if (url != null) {
        if (url.trim().isEmpty) {
          config.remove('url');
        } else {
          config['url'] = url.trim();
        }
      }
      if (selectedOperation != null) {
        if (selectedOperation == 'callTool') {
          config.remove('operation');
        } else {
          config['operation'] = selectedOperation;
        }
      }
      if (toolName != null) {
        if (toolName.trim().isEmpty) {
          config.remove('tool');
        } else {
          config['tool'] = toolName.trim();
        }
      }
      if (inputSchema != null) {
        config['parameters'] = Map<String, dynamic>.from(inputSchema);
      }
      if (fail != null) {
        if (fail) {
          config.remove('failOnToolError');
        } else {
          config['failOnToolError'] = false;
        }
      }
      update(AgentToolForm(
          name: tool.name,
          type: tool.type,
          description: tool.description,
          config: config,
          needsApproval: tool.needsApproval));
    }

    return Card(
      key: ValueKey('mcp-settings-${tool.name}'),
      margin: const EdgeInsets.only(top: 8, bottom: 8),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          const Row(children: [
            Icon(Icons.hub_outlined, size: 17),
            SizedBox(width: 7),
            Text('MCP server connection',
                style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700))
          ]),
          const SizedBox(height: 4),
          const Text(
              'Connects to a remote MCP server over Streamable HTTP. This config does not create, authenticate or health-check that server.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
          const SizedBox(height: 10),
          _field('mcp-${tool.name}-url', tool.config['url'], 'MCP endpoint URL',
              (v) => changeConfig(url: v)),
          if (_mcpServersFuture != null)
            FutureBuilder<List<McpServerChoice>>(
              future: _mcpServersFuture,
              builder: (context, snapshot) {
                if (snapshot.connectionState == ConnectionState.waiting) {
                  return const Padding(
                    padding: EdgeInsets.only(bottom: 8),
                    child: LinearProgressIndicator(minHeight: 2),
                  );
                }
                if (snapshot.hasError) {
                  return const Padding(
                    padding: EdgeInsets.only(bottom: 8),
                    child: Text(
                      'Saved MCP servers could not be loaded. Enter the endpoint URL manually.',
                      style: TextStyle(fontSize: 11, color: AppColors.warning),
                    ),
                  );
                }
                final servers = snapshot.data ?? const <McpServerChoice>[];
                if (servers.isEmpty) {
                  return const Padding(
                    padding: EdgeInsets.only(bottom: 8),
                    child: Text(
                      'No saved MCP servers are available. You can still enter any remote MCP endpoint above.',
                      style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
                    ),
                  );
                }
                final currentUrl = tool.config['url'] is String ? tool.config['url'] as String : '';
                final selected = servers.any((server) => server.endpoint == currentUrl)
                    ? currentUrl
                    : null;
                return Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: DropdownButtonFormField<String>(
                    key: ValueKey('mcp-${tool.name}-saved-server'),
                    value: selected,
                    isExpanded: true,
                    decoration: const InputDecoration(
                      labelText: 'Or use a saved Wayang MCP server',
                      helperText: 'Selecting one fills its endpoint URL only.',
                      isDense: true,
                      border: OutlineInputBorder(),
                    ),
                    items: [
                      for (final server in servers)
                        DropdownMenuItem(
                          value: server.endpoint,
                          child: Text('${server.title.isEmpty ? server.id : server.title} · ${server.id}', overflow: TextOverflow.ellipsis),
                        ),
                    ],
                    onChanged: (url) {
                      if (url != null) changeConfig(url: url);
                    },
                  ),
                );
              },
            ),
          DropdownButtonFormField<String>(
            key: ValueKey('mcp-${tool.name}-operation'),
            value: operation == 'listTools' ? 'listTools' : 'callTool',
            decoration: const InputDecoration(
                labelText: 'Operation',
                isDense: true,
                border: OutlineInputBorder()),
            items: const [
              DropdownMenuItem(value: 'callTool', child: Text('Call a tool')),
              DropdownMenuItem(
                  value: 'listTools', child: Text('List available tools'))
            ],
            onChanged: (v) {
              if (v != null) changeConfig(selectedOperation: v);
            },
          ),
          if (operation != 'listTools') ...[
            const SizedBox(height: 8),
            _mcpRemoteToolPicker(tool, changeConfig),
          ],
          SwitchListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text(
                  'Fail the agent step when the MCP tool returns an error',
                  style: TextStyle(fontSize: 12)),
              subtitle: const Text(
                  'Turn off only when the workflow should inspect an error result',
                  style: TextStyle(fontSize: 11)),
              value: failOnError,
              onChanged: (v) => changeConfig(fail: v)),
          const Text(
              r'Use ${secret:NAME} references for credentials in headers. Never paste tokens or passwords here. The server URL is subject to runtime URL/egress safeguards.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        ]),
      ),
    );
  }

  /// Uses imported tools/list metadata from the selected saved server; manual names remain supported.
  Widget _mcpRemoteToolPicker(
    AgentToolForm tool,
    void Function({String? url, String? selectedOperation, String? toolName, Map<String, dynamic>? inputSchema, bool? fail}) changeConfig,
  ) {
    if (_mcpServersFuture == null) {
      return _field('mcp-${tool.name}-tool', tool.config['tool'],
          'Remote tool name', (v) => changeConfig(toolName: v));
    }
    return FutureBuilder<List<McpServerChoice>>(
      future: _mcpServersFuture,
      builder: (context, snapshot) {
        if (snapshot.hasError || !snapshot.hasData) {
          return _field('mcp-${tool.name}-tool', tool.config['tool'],
              'Remote tool name', (v) => changeConfig(toolName: v));
        }
        final url = tool.config['url'] is String ? tool.config['url'] as String : '';
        McpServerChoice? server;
        for (final candidate in snapshot.data!) {
          if (candidate.endpoint == url) {
            server = candidate;
            break;
          }
        }
        final tools = server?.tools ?? const <McpToolChoice>[];
        if (server == null || tools.isEmpty) {
          return Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _field('mcp-${tool.name}-tool', tool.config['tool'],
                  'Remote tool name', (v) => changeConfig(toolName: v)),
              if (server != null)
                const Padding(
                  padding: EdgeInsets.only(bottom: 8),
                  child: Text(
                    'This server has no imported tool metadata. Enter the remote tool name manually.',
                    style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
                  ),
                ),
            ],
          );
        }
        final current = tool.config['tool'] is String ? tool.config['tool'] as String : '';
        final selected = tools.any((entry) => entry.name == current) ? current : null;
        final selectedTool = selected == null
            ? null
            : tools.firstWhere((entry) => entry.name == selected);
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            DropdownButtonFormField<String>(
              key: ValueKey('mcp-${tool.name}-remote-tool-picker'),
              value: selected,
              isExpanded: true,
              decoration: const InputDecoration(
                labelText: 'Remote tool from server catalog',
                helperText: 'Choose an imported operation to call.',
                isDense: true,
                border: OutlineInputBorder(),
              ),
              items: [
                for (final entry in tools)
                  DropdownMenuItem(
                    value: entry.name,
                    child: Text(entry.name, overflow: TextOverflow.ellipsis),
                  ),
              ],
              onChanged: (name) {
                if (name != null) changeConfig(toolName: name);
              },
            ),
            if (selectedTool != null) ...[
              const SizedBox(height: 6),
              Text(
                selectedTool.description.isEmpty
                    ? 'No description supplied by the MCP server.'
                    : selectedTool.description,
                style: const TextStyle(fontSize: 11, color: AppColors.textMutedDark),
              ),
              const SizedBox(height: 5),
              Wrap(
                spacing: 6,
                runSpacing: 4,
                children: [
                  if (selectedTool.readOnly)
                    const Chip(label: Text('Read-only', style: TextStyle(fontSize: 10)), visualDensity: VisualDensity.compact),
                  if (selectedTool.destructive)
                    const Chip(label: Text('Destructive hint', style: TextStyle(fontSize: 10)), visualDensity: VisualDensity.compact),
                  if (!selectedTool.readOnly && !selectedTool.destructive)
                    const Chip(label: Text('Write / unclassified', style: TextStyle(fontSize: 10)), visualDensity: VisualDensity.compact),
                ],
              ),
              Text(
                selectedTool.arguments.isEmpty
                    ? 'No named arguments declared.'
                    : 'Arguments: ${selectedTool.arguments.join(', ')}',
                style: const TextStyle(fontSize: 11, color: AppColors.textMutedDark),
              ),
              if (selectedTool.inputSchema.isNotEmpty) ...[
                const SizedBox(height: 8),
                if (tool.config['parameters'] is Map &&
                  !mcpInputSchemaMatches(
                    Map<String, dynamic>.from(tool.config['parameters'] as Map),
                    selectedTool.inputSchema,
                  ))
                const Padding(
                  padding: EdgeInsets.only(bottom: 6),
                  child: Text(
                    'The model argument schema differs from the latest imported MCP schema. Review it and reapply the remote schema if the operation contract changed.',
                    key: ValueKey('mcp-schema-drift-warning'),
                    style: TextStyle(fontSize: 11, color: AppColors.warning),
                  ),
                ),
              OutlinedButton.icon(
                  key: ValueKey('mcp-${tool.name}-apply-input-schema'),
                  onPressed: () => changeConfig(inputSchema: selectedTool.inputSchema),
                  icon: const Icon(Icons.schema_outlined, size: 16),
                  label: Text(tool.config['parameters'] is Map ? 'Replace model argument schema' : 'Use remote input schema'),
                ),
                const Text('This copies the remote JSON Schema into config.parameters so the model is asked for the declared inputs and Wayang checks arguments before calling the connector. It replaces any existing model argument schema; it does not change the MCP server.', style: TextStyle(fontSize: 10, color: AppColors.textMutedDark)),
              ],
              const Text(
                'MCP annotations are hints, not authorization or a safety guarantee. The server validates calls at runtime.',
                style: TextStyle(fontSize: 10, color: AppColors.textMutedDark),
              ),
            ] else ...[
              _field('mcp-${tool.name}-tool-manual', current,
                  'Custom remote tool name', (v) => changeConfig(toolName: v)),
              const Text(
                'This name is not in the imported catalog. You can still enter a custom remote tool name; runtime validation remains authoritative.',
                style: TextStyle(fontSize: 11, color: AppColors.warning),
              ),
            ],
          ],
        );
      },
    );
  }

  /// The connector type with the built-in types as suggestions; any other type name is still accepted.
  Widget _typeField(int i, AgentToolForm t, void Function(String) onChanged) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Autocomplete<String>(
        key: ValueKey('tool$i-type-$_epoch'),
        initialValue: TextEditingValue(text: t.type),
        optionsBuilder: (v) => [for (final t in _types) t.type]
            .where((c) => c.contains(v.text.trim().toLowerCase())),
        onSelected: onChanged,
        fieldViewBuilder: (context, controller, focus, onSubmit) => TextField(
          controller: controller,
          focusNode: focus,
          decoration: const InputDecoration(
              labelText: 'Connector type (http, mcp, ...)',
              isDense: true,
              border: OutlineInputBorder()),
          onChanged: onChanged,
        ),
      ),
    );
  }

  /// Less frequently changed execution limits stay available without dominating the first-run form.
  Widget _runtimeLimits(Map<String, dynamic> doc) => ExpansionTile(
        key: const ValueKey('agent-runtime-limits'),
        tilePadding: const EdgeInsets.symmetric(horizontal: 2),
        childrenPadding: const EdgeInsets.only(left: 12, right: 12, bottom: 8),
        title: const Text('Runtime limits',
            style: TextStyle(fontWeight: FontWeight.w700, fontSize: 13)),
        subtitle: const Text(
            'Advanced execution controls · defaults are applied when omitted'),
        children: [
          Row(children: [
            Expanded(
                child: _field('maxSteps', doc['maxSteps'], 'Max steps (1-50)',
                    (v) => _put(withInt(_doc ?? doc, 'maxSteps', v, 1, 50)),
                    number: true)),
            const SizedBox(width: 12),
            Expanded(
                child: _field(
                    'timeoutSeconds',
                    doc['timeoutSeconds'],
                    'Timeout seconds (1-3600)',
                    (v) => _put(
                        withInt(_doc ?? doc, 'timeoutSeconds', v, 1, 3600)),
                    number: true)),
          ]),
        ],
      );

  /// A consistent visual hierarchy for the long-form agent editor.
  /// Section labels remain plain text so existing forms and accessibility semantics stay intact.
  Widget _section(String title) {
    final lower = title.toLowerCase();
    final icon = lower.startsWith('basics')
        ? Icons.badge_outlined
        : lower.startsWith('persona')
            ? Icons.person_outline_rounded
            : lower.startsWith('instructions')
                ? Icons.subject_rounded
                : lower.startsWith('guardrails')
                    ? Icons.shield_outlined
                    : lower.startsWith('skills')
                        ? Icons.menu_book_outlined
                        : lower.startsWith('tools')
                            ? Icons.extension_outlined
                            : lower.startsWith('needs')
                                ? Icons.link_rounded
                                : Icons.tune_rounded;
    final description = lower.startsWith('basics')
        ? 'Give your agent a name and choose its model'
        : lower.startsWith('persona')
            ? 'Define its role, tone, language and boundaries'
            : lower.startsWith('instructions')
                ? 'Describe how it should behave and respond'
                : lower.startsWith('guardrails')
                    ? 'Set output limits and sensitive-data handling'
                    : lower.startsWith('skills')
                        ? 'Attach reusable instructions and capabilities'
                        : lower.startsWith('tools')
                            ? 'Choose the actions the agent can use'
                            : lower.startsWith('needs')
                                ? 'Declare connector requirements for this skill'
                                : '';
    return Container(
      key: ValueKey('agent-section-${lower.split(' ').first}'),
      margin: const EdgeInsets.only(top: 20, bottom: 8),
      padding: const EdgeInsets.only(bottom: 9),
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: AppColors.darkBorder)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: 30,
            height: 30,
            decoration: BoxDecoration(
              color: AppColors.primary.withValues(alpha: 0.14),
              borderRadius: BorderRadius.circular(8),
            ),
            child: Icon(icon, size: 16, color: AppColors.primaryBright),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title,
                    style: const TextStyle(
                        fontWeight: FontWeight.w700, fontSize: 13)),
                if (description.isNotEmpty) ...[
                  const SizedBox(height: 2),
                  Text(description,
                      style: const TextStyle(
                          fontSize: 11, color: AppColors.textMutedDark)),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _field(
      String name, Object? value, String label, void Function(String) onChanged,
      {int lines = 1, bool number = false}) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: TextFormField(
        key: ValueKey('$name-$_epoch'),
        initialValue: value == null ? '' : '$value',
        minLines: lines,
        maxLines: lines == 1 ? 1 : lines + 4,
        keyboardType: number ? TextInputType.number : null,
        decoration: InputDecoration(
            labelText: label,
            isDense: true,
            border: const OutlineInputBorder()),
        onChanged: onChanged,
      ),
    );
  }

  Widget _preview(String composed) => Container(
        width: double.infinity,
        margin: const EdgeInsets.only(top: 4),
        padding: const EdgeInsets.all(10),
        decoration: BoxDecoration(
            border: Border.all(
                color: AppColors.textMutedDark.withValues(alpha: 0.4)),
            borderRadius: BorderRadius.circular(6)),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          const Text(
              'What the model is told (placeholders are filled in at run time)',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
          const SizedBox(height: 4),
          SelectableText(composed.isEmpty ? '(nothing yet)' : composed,
              style: const TextStyle(fontFamily: 'monospace', fontSize: 12)),
        ]),
      );
}

/// A tool's free-form config as JSON: written back only while it parses as an object.
class _ConfigField extends StatefulWidget {
  const _ConfigField({super.key, required this.initial, required this.onValid});
  final Map<String, dynamic> initial;
  final void Function(Map<String, dynamic>) onValid;

  @override
  State<_ConfigField> createState() => _ConfigFieldState();
}

class _ConfigFieldState extends State<_ConfigField> {
  late final TextEditingController _c = TextEditingController(
      text: widget.initial.isEmpty ? '' : _json.convert(widget.initial));
  String? _error;

  @override
  void dispose() {
    _c.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return TextField(
      controller: _c,
      minLines: 2,
      maxLines: 8,
      style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
      decoration: InputDecoration(
        labelText: 'Config (JSON; use \${secret:NAME} for credentials)',
        isDense: true,
        border: const OutlineInputBorder(),
        errorText: _error,
      ),
      onChanged: (text) {
        final m = tryParseJsonObject(text);
        if (m == null) {
          setState(() => _error = 'Not a JSON object: not saved yet');
        } else {
          setState(() => _error = null);
          widget.onValid(m);
        }
      },
    );
  }
}
