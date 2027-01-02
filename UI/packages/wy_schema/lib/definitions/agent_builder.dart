import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:wy_core/core/utils.dart' show tryParseJsonObject;
import 'package:wy_core/theme/theme.dart';

import 'agent_builder_models.dart';
export 'agent_builder_models.dart';

part 'agent_builder/agent_builder_skills.dart';
part 'agent_builder/agent_builder_tools.dart';
part 'agent_builder/agent_builder_mcp.dart';
part 'agent_builder/agent_builder_presentation.dart';
part 'agent_builder/agent_builder_readiness.dart';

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
/// A saved agent offered by the Studio picker. The ID is the canonical value
/// written to tools[].config.agent; labels are presentation-only.
class AgentBuilderAgentChoice {
  const AgentBuilderAgentChoice({
    required this.id,
    required this.name,
    this.projectId,
    this.projectName,
  });
  final String id;
  final String name;
  final String? projectId;
  final String? projectName;
  String get label => projectName == null ? name : '$name · $projectName';
}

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


/// A safe starting point for a common agent task.
///
/// Applying a starter changes only persona and system instructions. It never
/// replaces the agent id, name, model, tools, skills, memory or other options.
class AgentStarterTemplate {
  const AgentStarterTemplate({
    required this.id,
    required this.title,
    required this.description,
    required this.role,
    required this.tone,
    required this.language,
    required this.boundaries,
    required this.systemPrompt,
  });

  final String id;
  final String title;
  final String description;
  final String role;
  final String tone;
  final String language;
  final List<String> boundaries;
  final String systemPrompt;
}

const agentStarterTemplates = <AgentStarterTemplate>[
  AgentStarterTemplate(
    id: 'customer-support',
    title: 'Customer support',
    description: 'Answer questions clearly and guide customers to next steps.',
    role: 'Customer support assistant',
    tone: 'Friendly, calm and professional',
    language: "Match the user's language",
    boundaries: [
      'Do not invent policies, prices, order status or account details.',
      'Ask for clarification when the request is ambiguous.',
      'Do not claim an action was completed unless a connected tool confirms it.',
    ],
    systemPrompt:
        'Help customers understand products and services, resolve common questions, and identify the next useful step. Use only information available in the conversation and connected sources. If you are unsure, say so and ask a focused question.',
  ),
  AgentStarterTemplate(
    id: 'research-assistant',
    title: 'Research assistant',
    description: 'Organize evidence, compare sources and explain uncertainty.',
    role: 'Research assistant',
    tone: 'Analytical, neutral and precise',
    language: "Match the user's language",
    boundaries: [
      'Distinguish verified facts from assumptions and interpretations.',
      'Do not fabricate sources, quotations or data.',
      'State when evidence is incomplete or conflicting.',
    ],
    systemPrompt:
        'Help investigate questions by structuring the problem, comparing available evidence, and summarizing findings. Explain important uncertainty and separate evidence from interpretation. Never invent citations or claim to have checked a source you did not access.',
  ),
  AgentStarterTemplate(
    id: 'knowledge-assistant',
    title: 'Knowledge assistant',
    description: 'Explain internal information and acknowledge missing context.',
    role: 'Knowledge assistant',
    tone: 'Clear, helpful and concise',
    language: "Match the user's language",
    boundaries: [
      'Use only knowledge sources actually made available to you.',
      'Do not present missing information as established fact.',
      'Protect confidential information and follow access permissions.',
    ],
    systemPrompt:
        'Help people find and understand information from the knowledge sources made available to you. Give direct answers, include relevant context, and identify gaps when the sources do not answer the question. Do not imply that a document or repository was searched unless it was actually available.',
  ),
];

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
      this.loadMcpServers,
      this.loadAgentChoices});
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

  /// Saved agents offered to agent tools. Optional for embedded hosts.
  final Future<List<AgentBuilderAgentChoice>> Function()? loadAgentChoices;

  /// Ids of the skills that exist, offered as one-tap suggestions in the agent form; null hides them.
  final Future<List<String>> Function()? loadSkillIds;

  /// Requirements from immutable published versions of selected skills, keyed by skill id.
  /// Missing keys mean metadata could not be inspected; an empty list means no prerequisites.
  final Future<Map<String, List<String>>> Function(List<String> skillIds)? loadSkillRequirements;

  @override
  State<AgentBuilder> createState() => _AgentBuilderState();
}

abstract class _AgentBuilderStateBase extends State<AgentBuilder> {
  // Shared state contract used by the focused Agent Builder mixins.
  Widget _skillView(Map<String, dynamic> doc);
  Widget _skillRequirements(Map<String, dynamic> doc);
  Widget _skillSuggestions(Map<String, dynamic> doc);
  Future<Map<String, List<String>>> _requirementsFor(List<String> ids);
  Widget _skillCompatibility(Map<String, dynamic> doc);
  Widget _selectedSkillChips(Map<String, dynamic> doc, List<String> selected,
      {required Set<String> unavailable});
  Widget _addTools(Map<String, dynamic> doc);
  Widget _catalogMenu(void Function(AgentToolForm) add);
  Widget _reuseButton(void Function(AgentToolForm) add);
  AgentPersonaForm _persona(
      {String? role, String? tone, String? language, List<String>? boundaries});
  String _freshToolName(List<AgentToolForm> tools);
  Widget _tool(Map<String, dynamic> doc, List<AgentToolForm> tools, int i);
  Widget _ragSearchSettings(
      AgentToolForm tool, void Function(AgentToolForm, {bool rebuild}) update);
  Widget _typeField(int i, AgentToolForm tool, void Function(String) onChanged);
  Widget _mcpSettings(
      AgentToolForm tool, void Function(AgentToolForm, {bool rebuild}) update);
  Widget _mcpRemoteToolPicker(
    AgentToolForm tool,
    void Function({String? url, String? selectedOperation, String? toolName,
      Map<String, dynamic>? inputSchema, bool? fail}) changeConfig,
  );
  Widget _runtimeLimits(Map<String, dynamic> doc);
  Widget _section(String title);
  Widget _field(String name, Object? value, String label,
      void Function(String) onChanged, {int lines = 1, bool number = false});
  Widget _preview(String composed);

  AgentBuilderSection _activeSection = AgentBuilderSection.behavior;
  String? _written;
  int _epoch = 0;
  List<ToolTypeInfo> _types = fallbackToolTypes();
  String? _requirementsCacheKey;
  Future<Map<String, List<String>>>? _requirementsCache;
  Future<List<McpServerChoice>>? _mcpServersFuture;
  Future<List<AgentBuilderAgentChoice>>? _agentChoicesFuture;

  Future<List<T>>? _safeLoad<T>(Future<List<T>> Function()? loader) {
    if (loader == null) return null;
    try {
      final future = loader();
      future.ignore();
      return future;
    } catch (error, stackTrace) {
      final future = Future<List<T>>.error(error, stackTrace);
      future.ignore();
      return future;
    }
  }

  @override
  void initState() {
    super.initState();
    widget.controller.addListener(_onController);
    _mcpServersFuture = _safeLoad(widget.loadMcpServers);
    _agentChoicesFuture = _safeLoad(widget.loadAgentChoices);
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
    if (oldWidget.loadAgentChoices != widget.loadAgentChoices) {
      _agentChoicesFuture = _safeLoad(widget.loadAgentChoices);
    }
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


  Widget _starterTemplatePicker(Map<String, dynamic> doc) {
    return ExpansionTile(
      key: const ValueKey('agent-starter-templates'),
      initiallyExpanded: false,
      tilePadding: EdgeInsets.zero,
      childrenPadding: const EdgeInsets.only(bottom: 12),
      leading: const Icon(Icons.auto_awesome_outlined),
      title: const Text('Start with a template'),
      subtitle: const Text(
        'Choose a common goal to fill persona and instructions. '
        'Existing persona and instructions will be replaced; other settings stay unchanged.',
      ),
      children: [
        for (final template in agentStarterTemplates)
          ListTile(
            key: ValueKey('agent-starter-template-${template.id}'),
            contentPadding: const EdgeInsets.symmetric(horizontal: 4),
            title: Text(template.title),
            subtitle: Text(template.description),
            trailing: const Icon(Icons.chevron_right_rounded),
            onTap: () async {
              final current = _doc ?? doc;
              final currentPersona = AgentPersonaForm.read(current);
              final hasExistingInstructions =
                  (current['systemPrompt'] is String &&
                      (current['systemPrompt'] as String).trim().isNotEmpty) ||
                  currentPersona.role.trim().isNotEmpty ||
                  currentPersona.tone.trim().isNotEmpty ||
                  currentPersona.language.trim().isNotEmpty ||
                  currentPersona.boundaries.isNotEmpty;
              if (hasExistingInstructions) {
                final confirmed = await showDialog<bool>(
                  context: context,
                  builder: (dialogContext) => AlertDialog(
                    title: const Text('Replace current instructions?'),
                    content: const Text(
                      'This replaces the current role, tone, language, '
                      'boundaries and system prompt. Your name, model, tools, '
                      'skills, memory and other settings are kept.',
                    ),
                    actions: [
                      TextButton(
                        onPressed: () => Navigator.pop(dialogContext, false),
                        child: const Text('Keep current'),
                      ),
                      FilledButton(
                        key: const ValueKey('apply-agent-starter-template'),
                        onPressed: () => Navigator.pop(dialogContext, true),
                        child: const Text('Replace instructions'),
                      ),
                    ],
                  ),
                );
                if (confirmed != true || !mounted) return;
              }
              final withPersonaFields = withPersona(
                current,
                this._persona(
                  role: template.role,
                  tone: template.tone,
                  language: template.language,
                  boundaries: template.boundaries,
                ),
              );
              _put(
                withText(
                  withPersonaFields,
                  'systemPrompt',
                  template.systemPrompt,
                ),
                rebuild: true,
              );
            },
          ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final doc = _doc;
    if (doc == null) {
      return const Center(
          child: Text(
              'The JSON is not an object. Fix it in the JSON view, then come back.'));
    }
    if (widget.skill) return this._skillView(doc);

    final persona = AgentPersonaForm.read(doc);
    final guard = AgentGuardrailsForm.read(doc);
    final tools = readTools(doc);
    final system =
        doc['systemPrompt'] is String ? doc['systemPrompt'] as String : '';

    final behavior = <Widget>[
      _starterTemplatePicker(doc),
      this._section('Basics'),
      this._field('model', doc['model'], 'Model (e.g. openai/gpt-4o)',
          (v) => _put(withText(_doc ?? doc, 'model', v))),
      this._field('name', doc['name'], 'Name',
          (v) => _put(withText(_doc ?? doc, 'name', v))),
      this._section('Persona'),
      this._field('role', persona.role, 'Role',
          (v) => _put(withPersona(_doc ?? doc, this._persona(role: v)))),
      this._field('tone', persona.tone, 'Tone',
          (v) => _put(withPersona(_doc ?? doc, this._persona(tone: v)))),
      this._field('language', persona.language, 'Reply language',
          (v) => _put(withPersona(_doc ?? doc, this._persona(language: v)))),
      this._field(
          'boundaries',
          persona.boundaries.join('\n'),
          'Boundaries, one per line (never do these)',
          (v) => _put(
              withPersona(_doc ?? doc, this._persona(boundaries: v.split('\n')))),
          lines: 3),
      this._section('Instructions'),
      this._field(
          'systemPrompt',
          system,
          'System prompt ({{ variable }} placeholders allowed)',
          (v) => _put(withText(_doc ?? doc, 'systemPrompt', v)),
          lines: 5),
      this._field(
          'inputTemplate',
          doc['inputTemplate'],
          'Input template (default {{ input }})',
          (v) => _put(withText(_doc ?? doc, 'inputTemplate', v)),
          lines: 2),
      this._preview(persona.compose(system)),
    ];

    final capabilities = <Widget>[
      this._section('Skills'),
      const Text(
        'Published skills add reusable instructions and tools to this agent.',
        style: TextStyle(fontSize: 12, color: AppColors.textMutedDark),
      ),
      this._field('skills', readSkills(doc).join('\n'), 'Skill ids',
          (v) => _put(withSkills(_doc ?? doc, v.split('\n'))),
          lines: 2),
      this._skillSuggestions(doc),
      this._skillCompatibility(doc),
      this._section('Tools'),
      if (tools.isEmpty)
        const Text(
          'No tools added yet. Add only the actions this agent needs.',
          style: TextStyle(fontSize: 12, color: AppColors.textMutedDark),
        ),
      for (var i = 0; i < tools.length; i++) this._tool(doc, tools, i),
      this._addTools(doc),
    ];

    final guardrails = <Widget>[
      this._section('Guardrails (enforced on what the agent returns)'),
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
      this._field('maxOutputChars', guard.maxOutputChars,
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
      this._field('blockedTerms', guard.blockedTerms.join('\n'),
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
            'Redaction is best effort. Guardrails do not filter the prompt or tool calls; tools that need approval are set in Capabilities.',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
      ),
    ];

    final runtime = <Widget>[
      const Text(
        'Optional execution limits. Leaving a value empty keeps the runtime default.',
        style: TextStyle(fontSize: 12, color: AppColors.textMutedDark),
      ),
      this._runtimeLimits(doc),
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
        _setupOverview(doc),
        const SizedBox(height: 8),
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
            key: ValueKey('agent-builder-${_activeSection.name}'),
            padding: const EdgeInsets.only(bottom: 24),
            children: sections[_activeSection]!,
          ),
        ),
      ],
    );
  }
}

class _AgentBuilderState extends _AgentBuilderStateBase
    with _AgentBuilderSkills, _AgentBuilderTools, _AgentBuilderMcp, _AgentBuilderPresentation {}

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
