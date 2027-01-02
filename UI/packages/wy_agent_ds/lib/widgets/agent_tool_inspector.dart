import 'package:material_ui/material_ui.dart';

import 'package:wy_agent_core/agent_model.dart';
import 'package:wy_agent_core/agent/agent_node.dart';
import 'package:wy_agent_core/agent/saved_agent.dart';

typedef AgentSavedAgentLoader = Future<List<AgentSavedAgent>> Function();
typedef AgentDelegationChanged = void Function(int sourceIndex, String agentId);

typedef AgentToolChanged = void Function(
  int sourceIndex,
  String name,
  String description,
  bool needsApproval,
);

/// Edits only the canonical, top-level tool metadata fields.
/// Connector-specific config remains owned by Basic/Pro and is never rendered here.
class AgentToolInspector extends StatefulWidget {
  const AgentToolInspector({
    super.key,
    required this.node,
    required this.onChanged,
    this.loadSavedAgents,
    this.onDelegationChanged,
  });

  final AgentNode node;
  final AgentToolChanged onChanged;
  final AgentSavedAgentLoader? loadSavedAgents;
  final AgentDelegationChanged? onDelegationChanged;

  @override
  State<AgentToolInspector> createState() => _AgentToolInspectorState();
}

class _AgentToolInspectorState extends State<AgentToolInspector> {
  late final TextEditingController _name;
  late final TextEditingController _description;
  Future<List<AgentSavedAgent>>? _savedAgentsFuture;

  @override
  void initState() {
    super.initState();
    _name = TextEditingController(text: widget.node.title);
    _description = TextEditingController(
      text: _descriptionFromNode(widget.node),
    );
    _savedAgentsFuture = widget.node.isDelegation
        ? widget.loadSavedAgents?.call()
        : null;
  }

  @override
  void didUpdateWidget(covariant AgentToolInspector oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.node.id != widget.node.id) {
      _name.text = widget.node.title;
      _description.text = _descriptionFromNode(widget.node);
    }
    if (!widget.node.isDelegation) {
      _savedAgentsFuture = null;
    } else if (!oldWidget.node.isDelegation ||
        oldWidget.node.id != widget.node.id ||
        oldWidget.loadSavedAgents != widget.loadSavedAgents) {
      _savedAgentsFuture = widget.loadSavedAgents?.call();
    }
  }

  @override
  void dispose() {
    _name.dispose();
    _description.dispose();
    super.dispose();
  }

  Widget _buildDelegationSettings(BuildContext context) {
    if (widget.loadSavedAgents == null || _savedAgentsFuture == null) {
      final selectedId = widget.node.delegationAgentId;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (selectedId == null)
            const Text(
              'No saved agent is selected. Choose the callee in the Basic or Pro tool configuration.',
            )
          else
            Text('Saved agent reference: $selectedId'),
          const Text(
            'Saved-agent discovery is not connected in this host; the existing reference is preserved.',
            key: ValueKey('blueprint-delegation-discovery-unavailable'),
            style: TextStyle(fontSize: 11),
          ),
        ],
      );
    }
    final selectedId = widget.node.delegationAgentId;
    return FutureBuilder<List<AgentSavedAgent>>(
      future: _savedAgentsFuture,
      builder: (context, snapshot) {
        if (snapshot.connectionState == ConnectionState.waiting) {
          return const Padding(
            padding: EdgeInsets.symmetric(vertical: 8),
            child: LinearProgressIndicator(minHeight: 2),
          );
        }
        if (snapshot.hasError) {
          return const Text(
            'Could not load saved agents. Your existing reference is unchanged.',
            key: ValueKey('blueprint-delegation-catalog-error'),
            style: TextStyle(fontSize: 11),
          );
        }
        final choices = snapshot.data ?? const <AgentSavedAgent>[];
        final available = choices
            .where((choice) => choice.id != widget.node.delegationAgentId)
            .toList();
        final exists =
            selectedId != null &&
            choices.any((choice) => choice.id == selectedId);
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (selectedId == null)
              const Text('No saved agent is selected.')
            else
              Text(
                'Saved agent reference: $selectedId',
                key: const ValueKey('blueprint-delegation-selected-id'),
              ),
            if (selectedId != null && !exists)
              const Padding(
                padding: EdgeInsets.only(top: 6),
                child: Text(
                  'This reference is not in the available catalog. It has been kept unchanged; server validation is authoritative.',
                  key: ValueKey('blueprint-delegation-unavailable'),
                  style: TextStyle(fontSize: 11),
                ),
              ),
            const SizedBox(height: 8),
            OutlinedButton.icon(
              key: const ValueKey('blueprint-delegation-agent-picker'),
              onPressed: available.isEmpty || widget.onDelegationChanged == null
                  ? null
                  : () async {
                      final picked = await _chooseSavedAgent(available);
                      if (!mounted || picked == null) return;
                      final index = widget.node.sourceIndex;
                      if (index != null) {
                        widget.onDelegationChanged!(index, picked.id);
                      }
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
                style: TextStyle(fontSize: 11),
              ),
            const Padding(
              padding: EdgeInsets.only(top: 6),
              child: Text(
                'Availability in this list does not prove that the selected release target supports delegation.',
                style: TextStyle(fontSize: 11),
              ),
            ),
          ],
        );
      },
    );
  }

  Future<AgentSavedAgent?> _chooseSavedAgent(List<AgentSavedAgent> choices) {
    return showDialog<AgentSavedAgent>(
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
                      key: const ValueKey('blueprint-delegation-agent-search'),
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
                                    : 'No agents match "$query".',
                              ),
                            )
                          : ListView.builder(
                              itemCount: filtered.length,
                              itemBuilder: (context, index) {
                                final choice = filtered[index];
                                return ListTile(
                                  key: ValueKey(
                                    'blueprint-delegation-choice-${choice.id}',
                                  ),
                                  leading: const Icon(Icons.smart_toy_outlined),
                                  title: Text(choice.name),
                                  subtitle: Text(
                                    [
                                      if (choice.projectName != null)
                                        choice.projectName!,
                                      'ID: ${choice.id}',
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

  String _descriptionFromNode(AgentNode node) {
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
                      Icon(
                        Icons.account_tree_outlined,
                        size: 16,
                        color: Theme.of(context)
                            .colorScheme
                            .onSecondaryContainer,
                      ),
                      const SizedBox(width: 6),
                      Text(
                        'Delegation',
                        style: Theme.of(context).textTheme.labelLarge,
                      ),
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
          decoration: const InputDecoration(
            labelText: 'Tool name',
            isDense: true,
          ),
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
          title: const Text(
            'Require approval before each call',
            style: TextStyle(fontSize: 12),
          ),
          subtitle: const Text(
            'Current runtime behavior: the call is refused; it does not pause for a human decision.',
            style: TextStyle(fontSize: 11),
          ),
          value: widget.node.needsApproval,
          onChanged: (value) {
            final index = widget.node.sourceIndex;
            if (index == null) return;
            widget.onChanged(
              index,
              _name.text.trim(),
              _description.text.trim(),
              value,
            );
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
