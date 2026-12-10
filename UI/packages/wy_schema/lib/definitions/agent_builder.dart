import 'dart:convert';

import 'package:material_ui/material_ui.dart';

part 'agent_builder/agent_builder_skills.dart';
part 'agent_builder/agent_builder_tools.dart';
part 'agent_builder/agent_builder_mcp.dart';
part 'agent_builder/agent_builder_presentation.dart';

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

/// Sections in the guided Agent Builder workspace.
enum AgentBuilderSection { behavior, capabilities, guardrails, runtime }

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
  AgentBuilderSection _activeSection = AgentBuilderSection.behavior;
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

    final behavior = <Widget>[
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
          persona.boundaries.join('\\n'),
          'Boundaries, one per line (never do these)',
          (v) => _put(
              withPersona(_doc ?? doc, _persona(boundaries: v.split('\\n')))),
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
    ];

    final capabilities = <Widget>[
      _section('Skills'),
      const Text(
        'Published skills add reusable instructions and tools to this agent.',
        style: TextStyle(fontSize: 12, color: AppColors.textMutedDark),
      ),
      _field('skills', readSkills(doc).join('\\n'), 'Skill ids',
          (v) => _put(withSkills(_doc ?? doc, v.split('\\n'))),
          lines: 2),
      _skillSuggestions(doc),
      _skillCompatibility(doc),
      _section('Tools'),
      if (tools.isEmpty)
        const Text(
          'No tools added yet. Add only the actions this agent needs.',
          style: TextStyle(fontSize: 12, color: AppColors.textMutedDark),
        ),
      for (var i = 0; i < tools.length; i++) _tool(doc, tools, i),
      _addTools(doc),
    ];

    final guardrails = <Widget>[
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
      _field('blockedTerms', guard.blockedTerms.join('\\n'),
          'Blocked terms, one per line (the whole answer is withheld if one appears)',
          (v) {
        final cur = AgentGuardrailsForm.read(_doc ?? doc);
        _put(withGuardrails(
            _doc ?? doc,
            AgentGuardrailsForm(
                maxOutputChars: cur.maxOutputChars,
                redact: cur.redact,
                blockedTerms: v.split('\\n'))));
      }, lines: 2),
      const Padding(
        padding: EdgeInsets.only(top: 4),
        child: Text(
            'Redaction is best effort. Guardrails do not filter the prompt or tool calls; tools that need approval are set in Capabilities.',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
      ),
    ];

    final runtime = <Widget>[
      _section('Runtime limits'),
      const Text(
        'Optional execution limits. Leaving a value empty keeps the runtime default.',
        style: TextStyle(fontSize: 12, color: AppColors.textMutedDark),
      ),
      _runtimeLimits(doc),
    ];

    final sections = <AgentBuilderSection, List<Widget>>{
      AgentBuilderSection.behavior: behavior,
      AgentBuilderSection.capabilities: capabilities,
      AgentBuilderSection.guardrails: guardrails,
      AgentBuilderSection.runtime: runtime,
    };
    final titles = <AgentBuilderSection, String>{
      AgentBuilderSection.behavior: 'Behavior',
      AgentBuilderSection.capabilities: 'Capabilities',
      AgentBuilderSection.guardrails: 'Guardrails',
      AgentBuilderSection.runtime: 'Runtime',
    };
    final descriptions = <AgentBuilderSection, String>{
      AgentBuilderSection.behavior: 'Define the agent identity and instructions.',
      AgentBuilderSection.capabilities: 'Choose reusable skills and allowed tools.',
      AgentBuilderSection.guardrails: 'Set output protections and restrictions.',
      AgentBuilderSection.runtime: 'Tune optional execution limits.',
    };

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            for (final section in AgentBuilderSection.values)
              ChoiceChip(
                key: ValueKey('agent-builder-section-${section.name}'),
                label: Text(titles[section]!),
                selected: _activeSection == section,
                onSelected: (_) => setState(() => _activeSection = section),
              ),
          ],
        ),
        const SizedBox(height: 8),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 4),
          child: Text(
            descriptions[_activeSection]!,
            style: Theme.of(context).textTheme.bodySmall,
          ),
        ),
        const SizedBox(height: 8),
        Expanded(
          child: ListView(
            key: PageStorageKey('agent-builder-${_activeSection.name}'),
            padding: const EdgeInsets.only(bottom: 24),
            children: sections[_activeSection]!,
          ),
        ),
      ],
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
