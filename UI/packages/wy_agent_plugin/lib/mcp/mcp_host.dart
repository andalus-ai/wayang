import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'mcp_models.dart';

/// Narrow capability port used by the MCP plugin.
///
/// Implementations own HTTP clients, authentication, tenant context and
/// authorization. The plugin receives typed catalog data only.
abstract interface class McpHost {
  Future<List<McpServerInfo>> listServers();
  Future<McpServerInfo> getServer(String id);
  Future<McpServerInfo> previewServer(Map<String, dynamic> request);
  Future<McpServerInfo> createServer(String id, Map<String, dynamic> request);
  Future<McpServerInfo> refreshServer(String id);
  Future<void> deleteServer(String id);
}

final mcpHostProvider = Provider<McpHost>((ref) {
  throw StateError('McpHost was not supplied by the containing application.');
});
