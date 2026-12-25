import 'mcp_tool_info.dart';

/// A generated server, or the result of a preview (then [id] is empty).
class McpServerInfo {
  const McpServerInfo({
    required this.id,
    required this.title,
    required this.baseUrl,
    required this.endpoint,
    required this.tools,
    required this.warnings,
    required this.security,
    this.sourceUrl,
  });
  final String id;
  final String title;
  final String baseUrl;
  final String endpoint;
  final String? sourceUrl;
  final List<McpToolInfo> tools;
  final List<String> warnings;
  final List<String> security;

  factory McpServerInfo.fromJson(Map<String, dynamic> j) => McpServerInfo(
        id: (j['id'] as String?) ?? '',
        title: (j['title'] as String?) ?? '',
        baseUrl: (j['baseUrl'] as String?) ?? '',
        endpoint: (j['endpoint'] as String?) ?? '',
        sourceUrl: j['sourceUrl'] as String?,
        tools: [
          for (final t in (j['tools'] as List? ?? const []))
            McpToolInfo.fromJson(Map<String, dynamic>.from(t as Map))
        ],
        warnings: [
          for (final w in (j['warnings'] as List? ?? const [])) w.toString()
        ],
        security: [
          for (final s in (j['security'] as List? ?? const []))
            if (s is Map)
              '${s['name']} (${s['type']}${s['scheme'] != null ? ' ${s['scheme']}' : ''})'
        ],
      );
}
