import 'model_catalog_model.dart';

export 'model_catalog_model.dart';

class ModelCatalogPage {
  const ModelCatalogPage({
    required this.catalogGeneration,
    required this.capturedAt,
    required this.totalCount,
    required this.offset,
    required this.limit,
    required this.discovery,
    required this.models,
  });

  final int catalogGeneration;
  final DateTime? capturedAt;

  /// Count after applying server-side filters, before pagination.
  final int totalCount;
  final int offset;
  final int limit;
  final ModelCatalogDiscovery discovery;
  final List<ModelCatalogModel> models;

  bool get hasMore => offset + models.length < totalCount;

  factory ModelCatalogPage.fromJson(Map<String, dynamic> json) {
    final rawModels = json['models'];
    final rawDiscovery = json['discovery'];
    if (rawModels is! List || rawDiscovery is! Map) {
      throw const FormatException('Model catalog response is missing models or discovery');
    }
    return ModelCatalogPage(
      catalogGeneration: catalogRequiredInt(json, 'catalogGeneration'),
      capturedAt: catalogOptionalDateTime(json['capturedAt']),
      totalCount: catalogRequiredInt(json, 'totalCount'),
      offset: catalogRequiredInt(json, 'offset'),
      limit: catalogRequiredInt(json, 'limit'),
      discovery: ModelCatalogDiscovery.fromJson(
        Map<String, dynamic>.from(rawDiscovery),
      ),
      models: List.unmodifiable(rawModels.map((value) {
        if (value is! Map) {
          throw const FormatException('Each model catalog entry must be an object');
        }
        return ModelCatalogModel.fromJson(Map<String, dynamic>.from(value));
      })),
    );
  }
}

class ModelCatalogDiscovery {
  const ModelCatalogDiscovery({
    required this.status,
    required this.sourceCount,
    required this.healthySourceCount,
    required this.degradedSourceCount,
    required this.failedSourceCount,
    required this.lastAttemptAt,
  });

  /// Kept as a string so newer server states remain forward-compatible.
  final String status;
  final int sourceCount;
  final int healthySourceCount;
  final int degradedSourceCount;
  final int failedSourceCount;
  final DateTime? lastAttemptAt;

  bool get isDegraded => status == 'DEGRADED';
  bool get isUnavailable => status == 'UNAVAILABLE';
  bool get isEmpty => status == 'EMPTY';
  bool get isAvailable => status == 'AVAILABLE';

  factory ModelCatalogDiscovery.fromJson(Map<String, dynamic> json) {
    final status = json['status'];
    if (status is! String || status.isEmpty) {
      throw const FormatException('Model catalog discovery status is required');
    }
    return ModelCatalogDiscovery(
      status: status,
      sourceCount: catalogRequiredInt(json, 'sourceCount'),
      healthySourceCount: catalogRequiredInt(json, 'healthySourceCount'),
      degradedSourceCount: catalogRequiredInt(json, 'degradedSourceCount'),
      failedSourceCount: catalogRequiredInt(json, 'failedSourceCount'),
      lastAttemptAt: catalogOptionalDateTime(json['lastAttemptAt']),
    );
  }
}
