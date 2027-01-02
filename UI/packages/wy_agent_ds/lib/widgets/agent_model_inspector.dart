import 'package:material_ui/material_ui.dart';

import 'package:wy_agent_core/agent_model.dart';

typedef AgentModelChanged = ValueChanged<String>;

/// Edits only the existing opaque legacy model string.
///
/// Provider identity and catalog-backed selection remain intentionally out of
/// scope until the canonical agent-selection/invocation contract is released.
class AgentModelInspector extends StatefulWidget {
  const AgentModelInspector({
    super.key,
    required this.node,
    required this.onChanged,
  });

  final AgentNode node;
  final AgentModelChanged onChanged;

  @override
  State<AgentModelInspector> createState() => _AgentModelInspectorState();
}

class _AgentModelInspectorState extends State<AgentModelInspector> {
  late final TextEditingController _model;

  @override
  void initState() {
    super.initState();
    _model = TextEditingController(text: widget.node.modelIdentifier);
  }

  @override
  void didUpdateWidget(covariant AgentModelInspector oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.node.modelIdentifier != widget.node.modelIdentifier) {
      _model.text = widget.node.modelIdentifier;
    }
  }

  @override
  void dispose() {
    _model.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Model identifier', style: Theme.of(context).textTheme.titleSmall),
        const SizedBox(height: 8),
        TextField(
          key: const ValueKey('blueprint-legacy-model-identifier'),
          controller: _model,
          decoration: const InputDecoration(
            labelText: 'Existing model value',
            helperText: 'Opaque legacy value. Keep its exact identifier; provider is not inferred.',
            border: OutlineInputBorder(),
            isDense: true,
          ),
        ),
        const SizedBox(height: 8),
        Align(
          alignment: Alignment.centerRight,
          child: FilledButton.icon(
            key: const ValueKey('blueprint-apply-model-identifier'),
            onPressed: () => widget.onChanged(_model.text),
            icon: const Icon(Icons.check, size: 16),
            label: const Text('Apply model value'),
          ),
        ),
        Text(
          'Catalog-backed provider/model selection will appear after the canonical selection and invocation contract is available. This editor writes only the existing model string.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
      ],
    );
  }
}
