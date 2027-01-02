import 'package:material_ui/material_ui.dart';

import 'package:wy_agent_core/agent/agent_changed.dart';
import 'package:wy_agent_core/agent_model.dart';
import 'package:wy_agent_core/mcp/agent_mcp_inspector.dart';
import 'agent_inspector_config.dart';
import 'agent_model_inspector.dart';
import 'agent_tool_inspector.dart';
import 'agent_rag_search_inspector.dart';
import 'package:wy_agent_ds/mcp/agent_mcp_inspector.dart';
import 'agent_runtime_inspector.dart';
import 'agent_guardrails_inspector.dart';

class AgentInspector extends StatelessWidget {
  const AgentInspector({
    super.key,
    required this.node,
    required this.onMove,
    required this.onUpdateTool,
    required this.onUpdateToolConfig,
    required this.onUpdateAgent,
    required this.onUpdateModel,
    required this.onUpdateRuntime,
    required this.onUpdateGuardrails,
    required this.mcpServers,
    required this.onUpdateMcpConfig,
    this.loadSavedAgents,
    this.onDelegationChanged,
  });

  final AgentNode? node;
  final ValueChanged<Offset> onMove;
  final AgentToolChanged onUpdateTool;
  final AgentToolConfigChanged onUpdateToolConfig;
  final AgentChanged onUpdateAgent;
  final AgentModelChanged onUpdateModel;
  final AgentRuntimeChanged onUpdateRuntime;
  final AgentGuardrailsChanged onUpdateGuardrails;
  final Future<List<AgentMcpServer>>? mcpServers;
  final AgentMcpConfigChanged onUpdateMcpConfig;
  final AgentSavedAgentLoader? loadSavedAgents;
  final AgentDelegationChanged? onDelegationChanged;

  @override
  Widget build(BuildContext context) {
    final selected = node;
    return Container(
      width: 272,
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: Theme.of(context).colorScheme.surface,
        border: Border.all(color: Theme.of(context).dividerColor),
        borderRadius: BorderRadius.circular(14),
      ),
      child: selected == null
          ? const Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(Icons.touch_app_outlined),
                SizedBox(height: 12),
                Text(
                  'Select a block',
                  style: TextStyle(fontWeight: FontWeight.w600),
                ),
                SizedBox(height: 6),
                Text('Choose a block on the blueprint to inspect its role.'),
              ],
            )
          : Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  selected.zone.label.toUpperCase(),
                  style: Theme.of(context).textTheme.labelSmall,
                ),
                const SizedBox(height: 10),
                Text(
                  selected.title,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                const SizedBox(height: 8),
                if (selected.kind == AgentNodeKind.model)
                  AgentModelInspector(node: selected, onChanged: onUpdateModel)
                else if (selected.kind == AgentNodeKind.guardrails)
                  AgentGuardrailsInspector(
                    node: selected,
                    onChanged: onUpdateGuardrails,
                  )
                else if (selected.kind == AgentNodeKind.runtime)
                  AgentRuntimeInspector(
                    node: selected,
                    onChanged: onUpdateRuntime,
                  )
                else if (selected.kind == AgentNodeKind.agent)
                  AgentInspectorConfig(node: selected, onChanged: onUpdateAgent)
                else if (selected.kind == AgentNodeKind.tool)
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      AgentToolInspector(
                        node: selected,
                        onChanged: onUpdateTool,
                        loadSavedAgents: loadSavedAgents,
                        onDelegationChanged: onDelegationChanged,
                      ),
                      if (selected.toolType == 'mcp') ...[
                        const Divider(height: 20),
                        AgentMcpInspector(
                          node: selected,
                          servers: mcpServers,
                          onChanged: onUpdateMcpConfig,
                        ),
                      ],
                      if (selected.toolType == 'rag-search') ...[
                        const Divider(height: 20),
                        AgentRagSearchInspector(
                          node: selected,
                          onChanged: onUpdateToolConfig,
                        ),
                      ],
                    ],
                  )
                else ...[
                  Text(selected.description),
                  const SizedBox(height: 8),
                  Text(
                    selected.kind == AgentNodeKind.skill
                        ? 'This is a reference to a published skill. Edit its content in the Skills workspace.'
                        : 'This block is currently informational. Use Basic or Pro to edit its configuration.',
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ],
                const SizedBox(height: 16),
                const Divider(),
                const SizedBox(height: 8),
                const Text(
                  'Move block',
                  style: TextStyle(fontWeight: FontWeight.w600),
                ),
                const SizedBox(height: 6),
                Wrap(
                  spacing: 4,
                  children: [
                    IconButton(
                      tooltip: 'Move left',
                      onPressed: () => onMove(const Offset(-24, 0)),
                      icon: const Icon(Icons.arrow_left),
                    ),
                    IconButton(
                      tooltip: 'Move right',
                      onPressed: () => onMove(const Offset(24, 0)),
                      icon: const Icon(Icons.arrow_right),
                    ),
                    IconButton(
                      tooltip: 'Move up',
                      onPressed: () => onMove(const Offset(0, -24)),
                      icon: const Icon(Icons.arrow_upward),
                    ),
                    IconButton(
                      tooltip: 'Move down',
                      onPressed: () => onMove(const Offset(0, 24)),
                      icon: const Icon(Icons.arrow_downward),
                    ),
                  ],
                ),
              ],
            ),
    );
  }
}
