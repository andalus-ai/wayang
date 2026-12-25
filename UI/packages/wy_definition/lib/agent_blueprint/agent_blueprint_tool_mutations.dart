/// Patches supported tool metadata without reserializing the tool or its config.
/// Patches tool metadata and the canonical agent-level requireApproval list.
///
/// The runtime contract is a list of tool names at the agent root, not a
/// needsApproval boolean on each tool. Legacy per-tool booleans are consumed
/// for migration and removed on the next edit.
///
/// Tool names are authorization identifiers for requireApproval. Blank or
/// duplicate names are rejected before any mutation so one tool cannot
/// accidentally inherit another tool's approval policy.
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
  final rawApprovals = document['requireApproval'];
  if (rawApprovals != null && rawApprovals is! List) return false;

  var parsedIndex = 0;
  for (var rawIndex = 0; rawIndex < rawTools.length; rawIndex++) {
    final raw = rawTools[rawIndex];
    if (raw is! Map) continue;
    if (parsedIndex++ != index) continue;

    final nextName = name.trim();
    if (nextName.isEmpty) return false;
    for (var candidateIndex = 0;
        candidateIndex < rawTools.length;
        candidateIndex++) {
      if (candidateIndex == rawIndex) continue;
      final candidate = rawTools[candidateIndex];
      if (candidate is! Map) continue;
      final candidateName = candidate['name'];
      if (candidateName is String &&
          candidateName.trim().isNotEmpty &&
          candidateName.trim().toLowerCase() == nextName.toLowerCase()) {
        return false;
      }
    }

    final updated = Map<String, dynamic>.from(raw);
    final previousName = updated['name'] is String
        ? (updated['name'] as String).trim()
        : '';
    updated['name'] = nextName;
    updated['description'] = description;
    updated.remove('needsApproval');
    rawTools[rawIndex] = updated;

    final approvals = rawApprovals == null
        ? <dynamic>[]
        : List<dynamic>.from(rawApprovals as List);
    final migrated = <dynamic>[];
    for (final entry in approvals) {
      if (entry == previousName || entry == nextName) continue;
      migrated.add(entry);
    }
    if (needsApproval) {
      migrated.add(nextName);
    }
    if (migrated.isEmpty) {
      document.remove('requireApproval');
    } else {
      document['requireApproval'] = migrated;
    }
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
    final tool = rawTools[rawIndex] as Map;
    final name = tool['name'];
    final rawApprovals = document['requireApproval'];
    if (rawApprovals != null && rawApprovals is! List) return false;
    if (rawApprovals is List && name is String) {
      final remaining = rawApprovals.where((entry) => entry != name).toList();
      if (remaining.isEmpty) {
        document.remove('requireApproval');
      } else {
        document['requireApproval'] = remaining;
      }
    }
    rawTools.removeAt(rawIndex);
    return true;
  }
  return false;
}
