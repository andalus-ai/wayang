/// One tool of a generated MCP server (the MCP `tools/list` entry).
class McpToolInfo {
  const McpToolInfo(
      {required this.name,
      required this.description,
      required this.readOnly,
      required this.destructive,
      required this.args,
      this.inputSchema = const {}});
  final String name;
  final String description;
  final bool readOnly;
  final bool destructive;
  final List<String> args;
  final Map<String, dynamic> inputSchema;

  factory McpToolInfo.fromJson(Map<String, dynamic> j) {
    final ann = j['annotations'] is Map
        ? Map<String, dynamic>.from(j['annotations'] as Map)
        : <String, dynamic>{};
    final schema = j['inputSchema'] is Map
        ? Map<String, dynamic>.from(j['inputSchema'] as Map)
        : <String, dynamic>{};
    final props = schema['properties'] is Map
        ? Map<String, dynamic>.from(schema['properties'] as Map)
        : <String, dynamic>{};
    return McpToolInfo(
      name: (j['name'] as String?) ?? '',
      description: (j['description'] as String?) ?? '',
      readOnly: ann['readOnlyHint'] == true,
      destructive: ann['destructiveHint'] == true,
      args: props.keys.toList(),
      inputSchema: schema,
    );
  }
}
