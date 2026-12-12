import 'package:flutter/material.dart';

import 'agent_blueprint_model.dart';

typedef AgentBlueprintAgentChanged = void Function({
  required String name,
  required String role,
  required String tone,
  required String language,
  required List<String> boundaries,
  required String systemPrompt,
  required String inputTemplate,
});

/// Edits the agent's identity and behavior without taking ownership of
/// model routing, tools, skills, guardrails, or runtime settings.
class AgentBlueprintAgentInspector extends StatefulWidget {
  const AgentBlueprintAgentInspector({
    super.key,
    required this.node,
    required this.onChanged,
  });

  final AgentBlueprintNode node;
  final AgentBlueprintAgentChanged onChanged;

  @override
  State<AgentBlueprintAgentInspector> createState() =>
      _AgentBlueprintAgentInspectorState();
}

class _AgentBlueprintAgentInspectorState
    extends State<AgentBlueprintAgentInspector> {
  late final TextEditingController _name;
  late final TextEditingController _role;
  late final TextEditingController _tone;
  late final TextEditingController _language;
  late final TextEditingController _boundaries;
  late final TextEditingController _systemPrompt;
  late final TextEditingController _inputTemplate;

  String _personaText(String key) {
    final value = widget.node.agentPersona[key];
    if (key == 'boundaries' && value is List) {
      return value.whereType<String>().join('\n');
    }
    return value is String ? value : '';
  }

  @override
  void initState() {
    super.initState();
    _name = TextEditingController(text: widget.node.agentName);
    _role = TextEditingController(text: _personaText('role'));
    _tone = TextEditingController(text: _personaText('tone'));
    _language = TextEditingController(text: _personaText('language'));
    _boundaries = TextEditingController(text: _personaText('boundaries'));
    _systemPrompt = TextEditingController(text: widget.node.systemPrompt);
    _inputTemplate = TextEditingController(text: widget.node.inputTemplate);
  }

  @override
  void didUpdateWidget(covariant AgentBlueprintAgentInspector oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.node.id != widget.node.id ||
        oldWidget.node.agentName != widget.node.agentName ||
        _personaChanged(oldWidget.node.agentPersona, widget.node.agentPersona) ||
        oldWidget.node.systemPrompt != widget.node.systemPrompt ||
        oldWidget.node.inputTemplate != widget.node.inputTemplate) {
      _name.text = widget.node.agentName;
      _role.text = _personaText('role');
      _tone.text = _personaText('tone');
      _language.text = _personaText('language');
      _boundaries.text = _personaText('boundaries');
      _systemPrompt.text = widget.node.systemPrompt;
      _inputTemplate.text = widget.node.inputTemplate;
    }
  }

  bool _personaChanged(Map<String, dynamic> before, Map<String, dynamic> after) {
    for (final key in ['role', 'tone', 'language']) {
      if (before[key] != after[key]) return true;
    }
    final oldBoundaries = before['boundaries'];
    final newBoundaries = after['boundaries'];
    if (oldBoundaries is List && newBoundaries is List) {
      if (oldBoundaries.length != newBoundaries.length) return true;
      for (var i = 0; i < oldBoundaries.length; i++) {
        if (oldBoundaries[i] != newBoundaries[i]) return true;
      }
    } else if (oldBoundaries != newBoundaries) {
      return true;
    }
    return false;
  }

  @override
  void dispose() {
    _name.dispose();
    _role.dispose();
    _tone.dispose();
    _language.dispose();
    _boundaries.dispose();
    _systemPrompt.dispose();
    _inputTemplate.dispose();
    super.dispose();
  }

  void _apply() {
    widget.onChanged(
      name: _name.text,
      role: _role.text,
      tone: _tone.text,
      language: _language.text,
      boundaries: _boundaries.text.split('\n'),
      systemPrompt: _systemPrompt.text,
      inputTemplate: _inputTemplate.text,
    );
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Identity & behavior', style: Theme.of(context).textTheme.titleSmall),
        const SizedBox(height: 8),
        TextField(
          key: ValueKey('blueprint-agent-name-${widget.node.id}'),
          controller: _name,
          decoration: const InputDecoration(labelText: 'Agent name', isDense: true),
        ),
        const SizedBox(height: 8),
        TextField(
          key: ValueKey('blueprint-agent-role-${widget.node.id}'),
          controller: _role,
          decoration: const InputDecoration(labelText: 'Role', isDense: true),
        ),
        const SizedBox(height: 8),
        TextField(
          key: ValueKey('blueprint-agent-tone-${widget.node.id}'),
          controller: _tone,
          decoration: const InputDecoration(labelText: 'Tone', isDense: true),
        ),
        const SizedBox(height: 8),
        TextField(
          key: ValueKey('blueprint-agent-language-${widget.node.id}'),
          controller: _language,
          decoration: const InputDecoration(labelText: 'Reply language', isDense: true),
        ),
        const SizedBox(height: 8),
        TextField(
          key: ValueKey('blueprint-agent-boundaries-${widget.node.id}'),
          controller: _boundaries,
          minLines: 2,
          maxLines: 4,
          decoration: const InputDecoration(
            labelText: 'Boundaries (one per line)',
            helperText: 'Rules the agent should not cross.',
            border: OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 8),
        TextField(
          key: ValueKey('blueprint-agent-system-prompt-${widget.node.id}'),
          controller: _systemPrompt,
          minLines: 3,
          maxLines: 7,
          decoration: const InputDecoration(
            labelText: 'System prompt',
            helperText: 'Core instructions for the agent. Template placeholders remain literal.',
            border: OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 8),
        TextField(
          key: ValueKey('blueprint-agent-input-template-${widget.node.id}'),
          controller: _inputTemplate,
          minLines: 2,
          maxLines: 4,
          decoration: const InputDecoration(
            labelText: 'Input template',
            helperText: 'Optional; the runtime default applies when empty.',
            border: OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 8),
        Align(
          alignment: Alignment.centerRight,
          child: FilledButton.icon(
            key: const ValueKey('blueprint-apply-agent-behavior'),
            onPressed: _apply,
            icon: const Icon(Icons.check, size: 16),
            label: const Text('Apply behavior'),
          ),
        ),
        Text(
          'This edits instructions and persona only. Model selection, guardrails, tools, skills and runtime policy remain separate settings.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
      ],
    );
  }
}
