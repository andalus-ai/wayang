import 'package:wy_core/utils/utils.dart';

/// One entry of `GET /api/v1/catalog/nodes`: what the palette shows and the JSON-schema of the node's config.
class NodeCatalogEntry {
  const NodeCatalogEntry({
    required this.type,
    required this.label,
    required this.category,
    required this.description,
    required this.waits,
    required this.maxIncoming,
    required this.maxOutgoing,
    required this.configSchema,
  });

  final String type;
  final String label;
  final String category;
  final String description;
  final bool waits;
  final int maxIncoming;
  final int maxOutgoing;
  final Map<String, dynamic> configSchema;

  List<String> get requiredKeys =>
      [for (final r in asList(configSchema['required'])) '$r'];
  Map<String, dynamic> get properties => asMap(configSchema['properties']);

  factory NodeCatalogEntry.fromJson(Map<String, dynamic> j) => NodeCatalogEntry(
        type: j['type'] as String,
        label: (j['label'] as String?) ?? (j['type'] as String),
        category: (j['category'] as String?) ?? 'Other',
        description: (j['description'] as String?) ?? '',
        waits: j['waits'] == true,
        maxIncoming: (j['maxIncoming'] as num?)?.toInt() ?? 0,
        maxOutgoing: (j['maxOutgoing'] as num?)?.toInt() ?? 0,
        configSchema: asMap(j['configSchema']),
      );
}
