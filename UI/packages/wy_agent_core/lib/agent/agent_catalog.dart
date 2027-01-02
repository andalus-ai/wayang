/// A typed, display-only drag payload from the capability catalog.
enum AgentCatalogItemKind { tool, skill }

class AgentCatalogDragData {
  const AgentCatalogDragData({
    required this.kind,
    required this.identifier,
    required this.label,
  });

  final AgentCatalogItemKind kind;
  final String identifier;
  final String label;
}
