/// Plugin-owned, transport-neutral MCP catalog models.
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
}

class McpToolInfo {
  const McpToolInfo({
    required this.name,
    required this.description,
    required this.readOnly,
    required this.destructive,
    required this.args,
    this.inputSchema = const {},
  });
  final String name;
  final String description;
  final bool readOnly;
  final bool destructive;
  final List<String> args;
  final Map<String, dynamic> inputSchema;
}
