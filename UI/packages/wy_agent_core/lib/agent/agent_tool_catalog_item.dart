/// Safe, display-only projection of a connector type catalog entry.
class AgentToolCatalogItem {
  const AgentToolCatalogItem({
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
