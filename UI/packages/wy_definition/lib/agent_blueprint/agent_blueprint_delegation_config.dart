/// Updates only the saved-agent reference for a canonical `type: agent` tool.
///
/// Unknown tool fields and every other config entry are retained.
bool updateBlueprintDelegationAgent(
  Map<String, dynamic> document,
  int index,
  String agentId,
) {
  if (index < 0 || agentId.trim().isEmpty) return false;
  final rawTools = document['tools'];
  if (rawTools is! List) return false;

  var parsedIndex = 0;
  for (var rawIndex = 0; rawIndex < rawTools.length; rawIndex++) {
    final raw = rawTools[rawIndex];
    if (raw is! Map) continue;
    if (parsedIndex++ != index) continue;
    if (raw['type'] is! String ||
        (raw['type'] as String).trim() != 'agent') {
      return false;
    }
    final existingConfig = raw['config'];
    if (existingConfig != null && existingConfig is! Map) return false;

    final updated = Map<String, dynamic>.from(raw);
    final config = existingConfig is Map
        ? Map<String, dynamic>.from(existingConfig)
        : <String, dynamic>{};
    config['agent'] = agentId.trim();
    updated['config'] = config;
    rawTools[rawIndex] = updated;
    return true;
  }
  return false;
}
