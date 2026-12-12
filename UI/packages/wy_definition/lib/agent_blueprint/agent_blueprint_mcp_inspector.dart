import 'dart:convert';

import 'package:flutter/material.dart';

import 'agent_blueprint_model.dart';
import 'agent_blueprint_mcp_config.dart';

class AgentBlueprintMcpTool {
  const AgentBlueprintMcpTool({
    required this.name,
    this.description = '',
    this.inputSchema = const {},
    this.readOnly = false,
    this.destructive = false,
  });

  final String name;
  final String description;
  final Map<String, dynamic> inputSchema;
  final bool readOnly;
  final bool destructive;
}

class AgentBlueprintMcpServer {
  const AgentBlueprintMcpServer({
    required this.id,
    required this.title,
    required this.endpoint,
    this.tools = const [],
  });

  final String id;
  final String title;
  final String endpoint;
  final List<AgentBlueprintMcpTool> tools;
}

typedef AgentBlueprintMcpConfigChanged = void Function(
  int sourceIndex,
  Map<String, dynamic> config,
);

/// Guided MCP editor reusing saved endpoint and imported tools/list metadata.
/// Credentials remain opaque references and are never loaded into this widget.
class AgentBlueprintMcpInspector extends StatelessWidget {
  const AgentBlueprintMcpInspector({
    super.key,
    required this.node,
    required this.servers,
    required this.onChanged,
  });

  final AgentBlueprintNode node;
  final Future<List<AgentBlueprintMcpServer>>? servers;
  final AgentBlueprintMcpConfigChanged onChanged;

  void _update(Map<String, dynamic> config) {
    final index = node.sourceIndex;
    if (index != null) onChanged(index, config);
  }

  Map<String, dynamic> get _config => node.toolConfig;

  @override
  Widget build(BuildContext context) {
    final url = _config['url'] is String ? _config['url'] as String : '';
    final operation = _config['operation'] is String
        ? _config['operation'] as String
        : 'callTool';
    final toolName = _config['tool'] is String ? _config['tool'] as String : '';
    final failOnError = _config['failOnToolError'] != false;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('MCP server connection', style: Theme.of(context).textTheme.titleSmall),
        const SizedBox(height: 4),
        Text(
          'Configure a remote MCP endpoint. Saved server metadata and imported tools are authoring aids, not proof of connectivity or authorization.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
        const SizedBox(height: 10),
        TextFormField(
          key: ValueKey('blueprint-mcp-url-${node.id}'),
          initialValue: url,
          decoration: const InputDecoration(
            labelText: 'MCP endpoint URL',
            isDense: true,
            border: OutlineInputBorder(),
          ),
          onFieldSubmitted: (value) => _update(withBlueprintMcpUrl(_config, value)),
        ),
        if (servers != null) ...[
          const SizedBox(height: 8),
          FutureBuilder<List<AgentBlueprintMcpServer>>(
            future: servers,
            builder: (context, snapshot) {
              if (snapshot.connectionState == ConnectionState.waiting) {
                return const LinearProgressIndicator(minHeight: 2);
              }
              if (snapshot.hasError) {
                return Text('Saved MCP servers could not be loaded. Enter the endpoint URL manually.',
                    style: Theme.of(context).textTheme.bodySmall);
              }
              final entries = snapshot.data ?? const <AgentBlueprintMcpServer>[];
              if (entries.isEmpty) {
                return Text('No saved MCP servers are available. Manual endpoint entry remains supported.',
                    style: Theme.of(context).textTheme.bodySmall);
              }
              final selected = entries.any((entry) => entry.endpoint == url) ? url : null;
              return DropdownButtonFormField<String>(
                key: ValueKey('blueprint-mcp-server-${node.id}'),
                value: selected,
                isExpanded: true,
                decoration: const InputDecoration(
                  labelText: 'Saved Wayang MCP server',
                  helperText: 'Selecting a saved server copies its endpoint URL only.',
                  isDense: true,
                  border: OutlineInputBorder(),
                ),
                items: [
                  for (final entry in entries)
                    DropdownMenuItem(
                      value: entry.endpoint,
                      child: Text('${entry.title.isEmpty ? entry.id : entry.title} · ${entry.id}',
                          overflow: TextOverflow.ellipsis),
                    ),
                ],
                onChanged: (value) {
                  if (value != null) _update(withBlueprintMcpUrl(_config, value));
                },
              );
            },
          ),
        ],
        const SizedBox(height: 8),
        DropdownButtonFormField<String>(
          key: ValueKey('blueprint-mcp-operation-${node.id}-${operation}'),
          value: operation == 'callTool' || operation == 'listTools' ? operation : operation,
          isExpanded: true,
          decoration: const InputDecoration(
            labelText: 'Operation',
            isDense: true,
            border: OutlineInputBorder(),
          ),
          items: [
            const DropdownMenuItem(value: 'callTool', child: Text('Call a tool')),
            const DropdownMenuItem(value: 'listTools', child: Text('List available tools')),
            if (operation != 'callTool' && operation != 'listTools')
              DropdownMenuItem(value: operation, child: Text('Unrecognized current value · $operation')),
          ],
          onChanged: (value) {
            if (value != null) _update(withBlueprintMcpOperation(_config, value));
          },
        ),
        if (operation != 'listTools') ...[
          const SizedBox(height: 8),
          _toolPicker(context, url, toolName),
        ],
        SwitchListTile(
          key: ValueKey('blueprint-mcp-fail-on-error-${node.id}'),
          dense: true,
          contentPadding: EdgeInsets.zero,
          title: const Text('Fail the agent step when the MCP tool returns an error',
              style: TextStyle(fontSize: 12)),
          subtitle: const Text('Disable only when the agent should inspect an error result.',
              style: TextStyle(fontSize: 11)),
          value: failOnError,
          onChanged: (value) => _update(withBlueprintMcpFailOnError(_config, value)),
        ),
        const Text(
          r'Use ${secret:NAME} references for credentials in headers. Never paste tokens or passwords here.',
          style: TextStyle(fontSize: 11),
        ),
      ],
    );
  }

  Widget _toolPicker(BuildContext context, String url, String toolName) {
    if (servers == null) {
      return _manualToolField(toolName);
    }
    return FutureBuilder<List<AgentBlueprintMcpServer>>(
      future: servers,
      builder: (context, snapshot) {
        if (!snapshot.hasData || snapshot.hasError) return _manualToolField(toolName);
        AgentBlueprintMcpServer? server;
        for (final entry in snapshot.data!) {
          if (entry.endpoint == url) {
            server = entry;
            break;
          }
        }
        final tools = server?.tools ?? const <AgentBlueprintMcpTool>[];
        if (tools.isEmpty) {
          return Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _manualToolField(toolName),
              if (server != null)
                const Text('No imported tools/list metadata is available for this server. Enter a tool name manually.',
                    style: TextStyle(fontSize: 11)),
            ],
          );
        }
        final selected = tools.any((entry) => entry.name == toolName) ? toolName : null;
        final selectedTool = selected == null ? null : tools.firstWhere((entry) => entry.name == selected);
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            DropdownButtonFormField<String>(
              key: ValueKey('blueprint-mcp-tool-${node.id}'),
              value: selected,
              isExpanded: true,
              decoration: const InputDecoration(
                labelText: 'Remote tool from imported catalog',
                helperText: 'Imported descriptions and schemas are metadata supplied by the MCP server.',
                isDense: true,
                border: OutlineInputBorder(),
              ),
              items: [
                for (final entry in tools)
                  DropdownMenuItem(value: entry.name, child: Text(entry.name, overflow: TextOverflow.ellipsis)),
              ],
              onChanged: (value) {
                if (value != null) _update(withBlueprintMcpTool(_config, value));
              },
            ),
            if (selectedTool != null) ...[
              const SizedBox(height: 5),
              Text(selectedTool.description.isEmpty ? 'No description supplied by the MCP server.' : selectedTool.description,
                  style: Theme.of(context).textTheme.bodySmall),
              Wrap(
                spacing: 6,
                children: [
                  if (selectedTool.readOnly) const Chip(label: Text('Read-only')),
                  if (selectedTool.destructive) const Chip(label: Text('Destructive hint')),
                  if (!selectedTool.readOnly && !selectedTool.destructive) const Chip(label: Text('Write / unclassified')),
                ],
              ),
              if (selectedTool.inputSchema.isNotEmpty) ...[
                Text('Imported input schema: ${_schemaSummary(selectedTool.inputSchema)}',
                    style: Theme.of(context).textTheme.bodySmall),
                OutlinedButton.icon(
                  key: ValueKey('blueprint-mcp-apply-schema-${node.id}'),
                  onPressed: () => _update(withBlueprintMcpInputSchema(_config, selectedTool.inputSchema)),
                  icon: const Icon(Icons.schema_outlined, size: 16),
                  label: Text(_config['parameters'] is Map ? 'Replace model argument schema' : 'Use remote input schema'),
                ),
                Text('This copies the schema to config.parameters; it does not change the server or grant access.',
                    style: Theme.of(context).textTheme.bodySmall),
              ],
              const Text('MCP annotations are hints, not authorization or a safety guarantee.',
                  style: TextStyle(fontSize: 11)),
            ],
            if (selectedTool == null) ...[
              _manualToolField(toolName),
              const Text('This name is not in the imported catalog. Runtime validation remains authoritative.',
                  style: TextStyle(fontSize: 11)),
            ],
          ],
        );
      },
    );
  }

  Widget _manualToolField(String value) => TextFormField(
        key: ValueKey('blueprint-mcp-manual-tool-${node.id}-$value'),
        initialValue: value,
        decoration: const InputDecoration(
          labelText: 'Remote tool name',
          isDense: true,
          border: OutlineInputBorder(),
        ),
        onFieldSubmitted: (name) => _update(withBlueprintMcpTool(_config, name)),
      );

  String _schemaSummary(Map<String, dynamic> schema) {
    final properties = schema['properties'];
    final names = properties is Map ? properties.keys.map((key) => key.toString()).toList() : <String>[];
    return names.isEmpty ? 'no named properties' : names.join(', ');
  }
}
