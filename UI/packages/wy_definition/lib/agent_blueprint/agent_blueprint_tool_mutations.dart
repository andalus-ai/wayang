/// Patches supported tool metadata without reserializing the tool or its config.
bool updateBlueprintToolMetadata(
  Map<String, dynamic> document, {
  required int index,
  required String name,
  required String description,
  required bool needsApproval,
}) {
  if (index < 0) return false;
  final rawTools = document['tools'];
  if (rawTools is! List) return false;

  var parsedIndex = 0;
  for (var rawIndex = 0; rawIndex < rawTools.length; rawIndex++) {
    final raw = rawTools[rawIndex];
    if (raw is! Map) continue;
    if (parsedIndex++ != index) continue;

    final updated = Map<String, dynamic>.from(raw);
    updated['name'] = name;
    updated['description'] = description;
    updated['needsApproval'] = needsApproval;
    rawTools[rawIndex] = updated;
    return true;
  }
  return false;
}

/// Removes one parsed tool reference while retaining malformed/unknown list entries.
bool removeBlueprintToolReference(Map<String, dynamic> document, int index) {
  if (index < 0) return false;
  final rawTools = document['tools'];
  if (rawTools is! List) return false;

  var parsedIndex = 0;
  for (var rawIndex = 0; rawIndex < rawTools.length; rawIndex++) {
    if (rawTools[rawIndex] is! Map) continue;
    if (parsedIndex++ != index) continue;
    rawTools.removeAt(rawIndex);
    return true;
  }
  return false;
}
