import 'package:flutter/material.dart';

import 'agent_blueprint_model.dart';
import 'agent_blueprint_catalog_model.dart';

typedef AgentBlueprintSavedAgentLoader = Future<List<AgentBlueprintSavedAgent>> Function();
typedef AgentBlueprintDelegationChanged = void Function(int sourceIndex, String agentId);

typedef AgentBlueprintToolChanged = void Function(
  int sourceIndex,
  String name,
  String description,
  bool needsApproval,
);

/// Edits only the canonical, top-level tool metadata fields.
/// Connector-specific config remains owned by Basic/Pro and is never rendered here.
class AgentBlueprintToolInspector extends StatefulWidget {
  const AgentBlueprintToolInspector({
    super.key,
    required this.node,
    required this.onChanged,
    this.loadSavedAgents,
    this.onDelegationChanged,
  });

  final AgentBlueprintNode node;
  final AgentBlueprintToolChanged onChanged;
  final AgentBlueprintSavedAgentLoader? loadSavedAgents;
  final AgentBlueprintDelegationChanged? onDelegationChanged;

  @override
  State<AgentBlueprintToolInspector> createState() =>
      _AgentBlueprintToolInspectorState();
}

class _AgentBlueprintToolInspectorState
    extends State<AgentBlueprintToolInspector> {
  late final TextEditingController _name;
  late final TextEditingController _description;
  Future<List<AgentBlueprintSavedAgent>>? _savedAgentsFuture;

  @override
  void initState() {
    super.initState();
    _name = TextEditingController(text: widget.node.title);
    _description = TextEditingController(
      text: _descriptionFromNode(widget.node),
    );
    _savedAgentsFuture = widget.loadSavedAgents?.call();
  }

  @override
  void didUpdateWidget(covariant AgentBlueprintToolInspector oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.node.id != widget.node.id) {
      _name.text = widget.node.title;
      _description.text = _descriptionFromNode(widget.node);
    }
    if (oldWidget.loadSavedAgents != widget.loadSavedAgents) {
      _savedAgentsFuture = widget.loadSavedAgents?.call();
    }
  }

  @override
  void dispose() {
    _name.dispose();
    _description.dispose();
    super.dispose();
  }

  String _descriptionFromNode(AgentBlueprintNode node) {
    // The projection stores the human-facing description separately from type/approval.
    return node.toolDescription ?? '';
  }

  void _save() {
    final index = widget.node.sourceIndex;
    if (index == null) return;
    widget.onChanged(
      index,
      _name.text.trim(),
      _description.text.trim(),
      widget.node.needsApproval,
    );
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (widget.node.isDelegation) ...[
          _buildDelegationSettings(context),
          const SizedBox(height: 10),
          DecoratedBox(
            decoration: BoxDecoration(
              color: Theme.of(context).colorScheme.secondaryContainer,
              borderRadius: BorderRadius.circular(10),
            ),
            child: Padding(
              padding: const EdgeInsets.all(10),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Icon(Icons.account_tree_outlined, size: 16,
                          color: Theme.of(context).colorScheme.onSecondaryContainer),
                      const SizedBox(width: 6),
                      Text('Delegation', style: Theme.of(context).textTheme.labelLarge),
                    ],
                  ),
                  const SizedBox(height: 6),
                  Text(
                    'This remains a tool call, not a canvas connection. Runtime support depends on the selected release target.',
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 10),
        ],
        TextFormField(
          key: ValueKey('blueprint-tool-name-${widget.node.id}'),
          controller: _name,
          decoration: const InputDecoration(labelText: 'Tool name', isDense: true),
          onFieldSubmitted: (_) => _save(),
        ),
        const SizedBox(height: 8),
        TextFormField(
          key: ValueKey('blueprint-tool-description-${widget.node.id}'),
          controller: _description,
          minLines: 2,
          maxLines: 4,
          decoration: const InputDecoration(
            labelText: 'Description the model sees',
            isDense: true,
            border: OutlineInputBorder(),
          ),
          onFieldSubmitted: (_) => _save(),
        ),
        SwitchListTile(
          key: ValueKey('blueprint-tool-approval-${widget.node.id}'),
          contentPadding: EdgeInsets.zero,
          dense: true,
          title: const Text('Require approval before each call', style: TextStyle(fontSize: 12)),
          subtitle: const Text(
            'Current runtime behavior: the call is refused; it does not pause for a human decision.',
            style: TextStyle(fontSize: 11),
          ),
          value: widget.node.needsApproval,
          onChanged: (value) {
            final index = widget.node.sourceIndex;
            if (index == null) return;
            widget.onChanged(index, _name.text.trim(), _description.text.trim(), value);
          },
        ),
        Align(
          alignment: Alignment.centerRight,
          child: TextButton.icon(
            key: const ValueKey('blueprint-apply-tool-changes'),
            onPressed: _save,
            icon: const Icon(Icons.check, size: 16),
            label: const Text('Apply changes'),
          ),
        ),
        Text(
          'Type: ${widget.node.toolType ?? 'unspecified'}. Connector settings and parameters are not exposed in this inspector.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
      ],
    );
  }
}
