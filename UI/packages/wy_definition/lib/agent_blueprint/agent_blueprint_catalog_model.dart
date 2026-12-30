/// Safe, display-only projection of a connector type catalog entry.
class AgentBlueprintToolCatalogItem {
  const AgentBlueprintToolCatalogItem({
    required this.type,
    required this.label,
    required this.description,
    required this.category,
    required this.source,
  });

  final String type;
  final String label;
  final String description;
  final String category;
  final String source;
}

/// A typed, display-only drag payload from the capability catalog.
enum AgentBlueprintCatalogItemKind { tool, skill }

class AgentBlueprintCatalogDragData {
  const AgentBlueprintCatalogDragData({
    required this.kind,
    required this.identifier,
    required this.label,
  });

  final AgentBlueprintCatalogItemKind kind;
  final String identifier;
  final String label;
}

/// Safe, display-only projection of a saved agent offered for delegation.
class AgentBlueprintSavedAgent {
  const AgentBlueprintSavedAgent({
    required this.id,
    required this.name,
    this.projectId,
    this.projectName,
  });

  final String id;
  final String name;
  final String? projectId;
  final String? projectName;

  String get label => projectName == null || projectName!.isEmpty
      ? name
      : '$name · $projectName';
}
