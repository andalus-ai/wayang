/// Copies a rag-search config and changes only its documented knowledge field.
Map<String, dynamic> withRagSearchKnowledge(
  Map<String, dynamic> config,
  String value,
) {
  final next = Map<String, dynamic>.from(config);
  if (value.trim().isEmpty) {
    next.remove('knowledge');
  } else {
    next['knowledge'] = value.trim();
  }
  return next;
}

/// Copies a rag-search config and changes only the retrieval method.
Map<String, dynamic> withRagSearchMethod(
  Map<String, dynamic> config,
  String method,
) {
  final next = Map<String, dynamic>.from(config);
  final retrieval = next['retrieval'] is Map
      ? Map<String, dynamic>.from(next['retrieval'] as Map)
      : <String, dynamic>{};
  retrieval['method'] = method;
  next['retrieval'] = retrieval;
  return next;
}

/// Copies a rag-search config and changes only the bounded topK setting.
Map<String, dynamic> withRagSearchTopK(
  Map<String, dynamic> config,
  int topK,
) {
  final next = Map<String, dynamic>.from(config);
  final retrieval = next['retrieval'] is Map
      ? Map<String, dynamic>.from(next['retrieval'] as Map)
      : <String, dynamic>{};
  retrieval['topK'] = topK.clamp(1, 50);
  next['retrieval'] = retrieval;
  return next;
}

/// Replaces one parsed tool's config while retaining all other tool/document fields.
bool updateBlueprintToolConfig(
  Map<String, dynamic> document,
  int index,
  Map<String, dynamic> config,
) {
  if (index < 0) return false;
  final rawTools = document['tools'];
  if (rawTools is! List) return false;

  var parsedIndex = 0;
  for (var rawIndex = 0; rawIndex < rawTools.length; rawIndex++) {
    final raw = rawTools[rawIndex];
    if (raw is! Map) continue;
    if (parsedIndex++ != index) continue;
    if (raw['type'] is! String ||
        (raw['type'] as String).trim() != 'rag-search') return false;

    final updated = Map<String, dynamic>.from(raw);
    updated['config'] = Map<String, dynamic>.from(config);
    rawTools[rawIndex] = updated;
    return true;
  }
  return false;
}
