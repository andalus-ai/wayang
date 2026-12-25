import 'package:flutter/material.dart';

import 'agent_blueprint_model.dart';

typedef AgentBlueprintRuntimeChanged = void Function({
  required String maxSteps,
  required String timeoutSeconds,
});

class AgentBlueprintRuntimeInspector extends StatefulWidget {
  const AgentBlueprintRuntimeInspector({
    super.key,
    required this.node,
    required this.onChanged,
  });

  final AgentBlueprintNode node;
  final AgentBlueprintRuntimeChanged onChanged;

  @override
  State<AgentBlueprintRuntimeInspector> createState() =>
      _AgentBlueprintRuntimeInspectorState();
}

class _AgentBlueprintRuntimeInspectorState
    extends State<AgentBlueprintRuntimeInspector> {
  late final TextEditingController _maxSteps;
  late final TextEditingController _timeoutSeconds;
  String? _error;

  @override
  void initState() {
    super.initState();
    _maxSteps = TextEditingController(
      text: widget.node.runtimeMaxSteps?.toString() ?? '',
    );
    _timeoutSeconds = TextEditingController(
      text: widget.node.runtimeTimeoutSeconds?.toString() ?? '',
    );
  }

  @override
  void didUpdateWidget(covariant AgentBlueprintRuntimeInspector oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.node.runtimeMaxSteps != widget.node.runtimeMaxSteps) {
      _maxSteps.text = widget.node.runtimeMaxSteps?.toString() ?? '';
    }
    if (oldWidget.node.runtimeTimeoutSeconds !=
        widget.node.runtimeTimeoutSeconds) {
      _timeoutSeconds.text =
          widget.node.runtimeTimeoutSeconds?.toString() ?? '';
    }
  }

  @override
  void dispose() {
    _maxSteps.dispose();
    _timeoutSeconds.dispose();
    super.dispose();
  }

  String? _validate(String value, {required int min, required int max}) {
    if (value.trim().isEmpty) return null;
    final parsed = int.tryParse(value.trim());
    if (parsed == null || parsed < min || parsed > max) {
      return 'Enter a whole number from $min to $max, or leave it empty.';
    }
    return null;
  }

  void _apply() {
    final stepsError = _validate(_maxSteps.text, min: 1, max: 50);
    final timeoutError = _validate(_timeoutSeconds.text, min: 1, max: 3600);
    if (stepsError != null || timeoutError != null) {
      setState(() => _error = stepsError ?? timeoutError);
      return;
    }
    setState(() => _error = null);
    widget.onChanged(
      maxSteps: _maxSteps.text,
      timeoutSeconds: _timeoutSeconds.text,
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Execution limits', style: theme.textTheme.titleSmall),
        const SizedBox(height: 6),
        Text(
          'Optional agent-level limits. Empty values use the runtime defaults.',
          style: theme.textTheme.bodySmall,
        ),
        const SizedBox(height: 12),
        TextField(
          key: const ValueKey('blueprint-runtime-max-steps'),
          controller: _maxSteps,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(
            labelText: 'Maximum steps (1–50)',
            border: OutlineInputBorder(),
            isDense: true,
          ),
        ),
        const SizedBox(height: 10),
        TextField(
          key: const ValueKey('blueprint-runtime-timeout'),
          controller: _timeoutSeconds,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(
            labelText: 'Timeout seconds (1–3600)',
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
            key: const ValueKey('blueprint-apply-runtime-limits'),
            onPressed: _apply,
            icon: const Icon(Icons.check, size: 16),
            label: const Text('Apply limits'),
          ),
        ),
      ],
    );
  }
}
