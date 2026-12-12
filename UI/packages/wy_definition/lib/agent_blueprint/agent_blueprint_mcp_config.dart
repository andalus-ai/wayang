/// Returns an MCP config copy with only the endpoint URL changed.
Map<String, dynamic> withBlueprintMcpUrl(Map<String, dynamic> config, String value) {
  final next = Map<String, dynamic>.from(config);
  if (value.trim().isEmpty) {
    next.remove('url');
  } else {
    next['url'] = value.trim();
  }
  return next;
}

/// Updates the selected MCP operation while retaining all other config fields.
Map<String, dynamic> withBlueprintMcpOperation(Map<String, dynamic> config, String value) {
  final next = Map<String, dynamic>.from(config);
  if (value == 'callTool') {
    next.remove('operation');
  } else {
    next['operation'] = value;
  }
  return next;
}

/// Updates the selected remote MCP tool name.
Map<String, dynamic> withBlueprintMcpTool(Map<String, dynamic> config, String value) {
  final next = Map<String, dynamic>.from(config);
  if (value.trim().isEmpty) {
    next.remove('tool');
  } else {
    next['tool'] = value.trim();
  }
  return next;
}

/// Copies an imported JSON Schema into config.parameters without altering other keys.
Map<String, dynamic> withBlueprintMcpInputSchema(
  Map<String, dynamic> config,
  Map<String, dynamic> schema,
) {
  final next = Map<String, dynamic>.from(config);
  next['parameters'] = _copyBlueprintMcpMap(schema);
  return next;
}

/// Updates the MCP error policy. The default true value is represented by omission.
Map<String, dynamic> withBlueprintMcpFailOnError(
  Map<String, dynamic> config,
  bool value,
) {
  final next = Map<String, dynamic>.from(config);
  if (value) {
    next.remove('failOnToolError');
  } else {
    next['failOnToolError'] = false;
  }
  return next;
}

/// Replaces config only when the parsed tool at [index] is an MCP tool.
bool updateBlueprintMcpToolConfig(
  Map<String, dynamic> document,
  int index,
  Map<String, dynamic> config,
) {
  if (index < 0 || document['tools'] is! List) return false;
  final tools = document['tools'] as List;
  var parsedIndex = 0;
  for (var rawIndex = 0; rawIndex < tools.length; rawIndex++) {
    final raw = tools[rawIndex];
    if (raw is! Map) continue;
    if (parsedIndex++ != index) continue;
    if (raw['type'] is! String || (raw['type'] as String).trim() != 'mcp') {
      return false;
    }
    final updated = Map<String, dynamic>.from(raw);
    updated['config'] = _copyBlueprintMcpMap(config);
    tools[rawIndex] = updated;
    return true;
  }
  return false;
}

Map<String, dynamic> _copyBlueprintMcpMap(Map value) => {
  for (final entry in value.entries)
    entry.key.toString(): _copyBlueprintMcpValue(entry.value),
};

Object? _copyBlueprintMcpValue(Object? value) {
  if (value is Map) return _copyBlueprintMcpMap(value);
  if (value is List) return value.map(_copyBlueprintMcpValue).toList();
  return value;
}
