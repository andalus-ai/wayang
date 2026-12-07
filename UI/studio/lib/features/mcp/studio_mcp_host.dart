import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_agent_plugin/mcp/mcp_host.dart';
import 'package:wy_agent_plugin/mcp/mcp_models.dart';

import 'mcp/mcp_server_info.dart' as studio_server;
import 'mcp/mcp_tool_info.dart' as studio_tool;
import '../studio/wayang_repository.dart';
import '../../providers/repository_provider.dart';

/// Studio-owned adapter. The plugin never sees the repository or API client.
class StudioMcpHost implements McpHost {
  StudioMcpHost(this._ref);
  final Ref _ref;

  WayangRepository get _repository => _ref.read(repositoryProvider);

  @override
  Future<List<McpServerInfo>> listServers() async =>
      (await _repository.listMcpServers()).map(_server).toList(growable: false);

  @override
  Future<McpServerInfo> getServer(String id) async =>
      _server(await _repository.getMcpServer(id));

  @override
  Future<McpServerInfo> previewServer(Map<String, dynamic> request) async =>
      _server(await _repository.previewMcpServer(request));

  @override
  Future<McpServerInfo> createServer(String id, Map<String, dynamic> request) async =>
      _server(await _repository.createMcpServer(id, request));

  @override
  Future<McpServerInfo> refreshServer(String id) async =>
      _server(await _repository.refreshMcpServer(id));

  @override
  Future<void> deleteServer(String id) => _repository.deleteMcpServer(id);

  McpServerInfo _server(studio_server.McpServerInfo value) => McpServerInfo(
        id: value.id,
        title: value.title,
        baseUrl: value.baseUrl,
        endpoint: value.endpoint,
        sourceUrl: value.sourceUrl,
        tools: value.tools.map(_tool).toList(growable: false),
        warnings: value.warnings,
        security: value.security,
      );

  McpToolInfo _tool(studio_tool.McpToolInfo value) => McpToolInfo(
        name: value.name,
        description: value.description,
        readOnly: value.readOnly,
        destructive: value.destructive,
        args: value.args,
        inputSchema: value.inputSchema,
      );
}
