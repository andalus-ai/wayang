part of '../agent_builder.dart';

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
