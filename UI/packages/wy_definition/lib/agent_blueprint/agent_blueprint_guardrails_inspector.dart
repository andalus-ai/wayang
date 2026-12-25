import 'package:flutter/material.dart';

import 'agent_blueprint_model.dart';

typedef AgentBlueprintGuardrailsChanged = void Function({
  required String maxOutputChars,
  required List<String> redact,
  required String blockedTerms,
});

class AgentBlueprintGuardrailsInspector extends StatefulWidget {
  const AgentBlueprintGuardrailsInspector({
    super.key,
    required this.node,
    required this.onChanged,
  });

  final AgentBlueprintNode node;
  final AgentBlueprintGuardrailsChanged onChanged;

  @override
  State<AgentBlueprintGuardrailsInspector> createState() =>
      _AgentBlueprintGuardrailsInspectorState();
}

class _AgentBlueprintGuardrailsInspectorState
    extends State<AgentBlueprintGuardrailsInspector> {
  static const _redactionKinds = ['email', 'phone', 'card'];
  late final TextEditingController _maxOutputChars;
  late final TextEditingController _blockedTerms;
  late Set<String> _redact;
  String? _error;

  @override
  void initState() {
    super.initState();
    _maxOutputChars = TextEditingController(
      text: widget.node.guardrailMaxOutputChars?.toString() ?? '',
    );
    _blockedTerms = TextEditingController(
      text: widget.node.guardrailBlockedTerms.join('\n'),
    );
    _redact = widget.node.guardrailRedact.toSet();
  }

  @override
  void didUpdateWidget(covariant AgentBlueprintGuardrailsInspector oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.node.guardrailMaxOutputChars !=
        widget.node.guardrailMaxOutputChars) {
      _maxOutputChars.text =
          widget.node.guardrailMaxOutputChars?.toString() ?? '';
    }
    if (oldWidget.node.guardrailBlockedTerms.join('\n') !=
        widget.node.guardrailBlockedTerms.join('\n')) {
      _blockedTerms.text = widget.node.guardrailBlockedTerms.join('\n');
    }
    if (oldWidget.node.guardrailRedact.join('|') !=
        widget.node.guardrailRedact.join('|')) {
      _redact = widget.node.guardrailRedact.toSet();
    }
  }

  @override
  void dispose() {
    _maxOutputChars.dispose();
    _blockedTerms.dispose();
    super.dispose();
  }

  void _apply() {
    final maxText = _maxOutputChars.text.trim();
    if (maxText.isNotEmpty) {
      final parsed = int.tryParse(maxText);
      if (parsed == null || parsed < 1 || parsed > 100000) {
        setState(() => _error = 'Enter a whole number from 1 to 100000, or leave it empty.');
        return;
      }
    }
    final terms = _blockedTerms.text
        .split('\n')
        .map((term) => term.trim())
        .where((term) => term.isNotEmpty)
        .toList();
    if (terms.length > 50) {
      setState(() => _error = 'Use no more than 50 blocked terms.');
      return;
    }
    if (terms.any((term) => term.length > 100)) {
      setState(() => _error = 'Each blocked term must be 100 characters or fewer.');
      return;
    }
    setState(() => _error = null);
    widget.onChanged(
      maxOutputChars: maxText,
      redact: _redactionKinds.where(_redact.contains).toList(),
      blockedTerms: terms.join('\n'),
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Output protections', style: theme.textTheme.titleSmall),
        const SizedBox(height: 6),
        Text(
          'These controls apply to text returned by the agent. They do not filter prompts or tool calls.',
          style: theme.textTheme.bodySmall,
        ),
        const SizedBox(height: 12),
        Text('Sensitive-data redaction', style: theme.textTheme.labelLarge),
        const SizedBox(height: 4),
        Wrap(
          spacing: 6,
          runSpacing: 4,
          children: [
            for (final kind in _redactionKinds)
              FilterChip(
                key: ValueKey('blueprint-redact-$kind'),
                label: Text(kind[0].toUpperCase() + kind.substring(1)),
                selected: _redact.contains(kind),
                onSelected: (selected) => setState(() {
                  if (selected) {
                    _redact.add(kind);
                  } else {
                    _redact.remove(kind);
                  }
                }),
              ),
          ],
        ),
        const SizedBox(height: 10),
        TextField(
          key: const ValueKey('blueprint-guardrails-max-output'),
          controller: _maxOutputChars,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(
            labelText: 'Maximum output characters (1–100000)',
            helperText: 'Leave empty for no output-length cap.',
            border: OutlineInputBorder(),
            isDense: true,
          ),
        ),
        const SizedBox(height: 10),
        TextField(
          key: const ValueKey('blueprint-guardrails-blocked-terms'),
          controller: _blockedTerms,
          minLines: 2,
          maxLines: 5,
          decoration: const InputDecoration(
            labelText: 'Blocked terms (one per line)',
            helperText: 'If a term appears in a returned text value, that value is withheld. Up to 50 terms, 100 characters each.',
            border: OutlineInputBorder(),
            isDense: true,
          ),
        ),
        if (_error != null) ...[
          const SizedBox(height: 8),
          Text(_error!, style: TextStyle(color: theme.colorScheme.error)),
        ],
        const SizedBox(height: 10),
        Align(
          alignment: Alignment.centerRight,
          child: FilledButton.icon(
            key: const ValueKey('blueprint-apply-guardrails'),
            onPressed: _apply,
            icon: const Icon(Icons.check, size: 16),
            label: const Text('Apply protections'),
          ),
        ),
        Text(
          'Redaction is best effort, not a guarantee that personal data is absent. Guardrails do not replace tool approval or access control.',
          style: theme.textTheme.bodySmall,
        ),
      ],
    );
  }
}
