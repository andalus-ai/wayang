import 'package:wayang_studio/features/api/api_client.dart';

/// Typed, read-only client for the Andalus application model catalog.
///
/// This client deliberately does not mutate agent definitions or infer a
/// provider from the legacy `model` string. Persisted selection semantics
/// remain owned by the separately versioned agent invocation contract.
class ModelCatalogClient {
  const ModelCatalogClient(this._api);

  final ApiClient _api;

  Future<ModelCatalogPage> list({
    String? providerId,
    String? capability,
    int offset = 0,
    int limit = 100,
  }) async {
    if (offset < 0) {
      throw ArgumentError.value(offset, 'offset', 'must not be negative');
    }
    if (limit < 1 || limit > 200) {
      throw ArgumentError.value(limit, 'limit', 'must be between 1 and 200');
    }

    final json = await _api.getJson(
      '/api/v1/models',
      query: {
        'providerId': providerId,
        'capability': capability,
        'offset': '$offset',
        'limit': '$limit',
      },
    );
    if (json is! Map) {
      throw const FormatException('Model catalog response must be a JSON object');
    }
    return ModelCatalogPage.fromJson(Map<String, dynamic>.from(json));
  }
}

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
      catalogGeneration: _requiredInt(json, 'catalogGeneration'),
      capturedAt: _optionalDateTime(json['capturedAt']),
      totalCount: _requiredInt(json, 'totalCount'),
      offset: _requiredInt(json, 'offset'),
      limit: _requiredInt(json, 'limit'),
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
      sourceCount: _requiredInt(json, 'sourceCount'),
      healthySourceCount: _requiredInt(json, 'healthySourceCount'),
      degradedSourceCount: _requiredInt(json, 'degradedSourceCount'),
      failedSourceCount: _requiredInt(json, 'failedSourceCount'),
      lastAttemptAt: _optionalDateTime(json['lastAttemptAt']),
    );
  }
}

class ModelCatalogModel {
  const ModelCatalogModel({
    required this.providerId,
    required this.modelId,
    required this.displayName,
    required this.revision,
    required this.capabilities,
    required this.limits,
    required this.deploymentLocation,
    required this.streamingSupported,
    required this.structuredOutputSupported,
    required this.provenance,
  });

  final String providerId;
  final String modelId;
  final String? displayName;
  final String? revision;
  final List<String> capabilities;
  final ModelCatalogLimits? limits;
  final String? deploymentLocation;
  final bool? streamingSupported;
  final bool? structuredOutputSupported;
  final ModelCatalogProvenance? provenance;

  factory ModelCatalogModel.fromJson(Map<String, dynamic> json) {
    final providerId = json['providerId'];
    final modelId = json['modelId'];
    final rawCapabilities = json['capabilities'];
    if (providerId is! String || providerId.isEmpty ||
        modelId is! String || modelId.isEmpty ||
        rawCapabilities is! List) {
      throw const FormatException('Model catalog entry has invalid provider/model identity or capabilities');
    }
    final rawLimits = json['limits'];
    final rawProvenance = json['provenance'];
    return ModelCatalogModel(
      providerId: providerId,
      modelId: modelId,
      displayName: _optionalString(json['displayName']),
      revision: _optionalString(json['revision']),
      capabilities: List.unmodifiable(rawCapabilities.map((value) {
        if (value is! String) {
          throw const FormatException('Model capabilities must be strings');
        }
        return value;
      })),
      limits: rawLimits == null
          ? null
          : ModelCatalogLimits.fromJson(_asMap(rawLimits, 'limits')),
      deploymentLocation: _optionalString(json['deploymentLocation']),
      streamingSupported: _optionalBool(json['streamingSupported']),
      structuredOutputSupported: _optionalBool(json['structuredOutputSupported']),
      provenance: rawProvenance == null
          ? null
          : ModelCatalogProvenance.fromJson(_asMap(rawProvenance, 'provenance')),
    );
  }
}

class ModelCatalogLimits {
  const ModelCatalogLimits({
    required this.contextTokens,
    required this.outputTokens,
  });

  final int contextTokens;
  final int outputTokens;

  factory ModelCatalogLimits.fromJson(Map<String, dynamic> json) =>
      ModelCatalogLimits(
        contextTokens: _requiredInt(json, 'contextTokens'),
        outputTokens: _requiredInt(json, 'outputTokens'),
      );
}

class ModelCatalogProvenance {
  const ModelCatalogProvenance({
    required this.source,
    required this.observedAt,
    required this.expiresAt,
  });

  final String source;
  final DateTime? observedAt;
  final DateTime? expiresAt;

  factory ModelCatalogProvenance.fromJson(Map<String, dynamic> json) {
    final source = json['source'];
    if (source is! String || source.isEmpty) {
      throw const FormatException('Model provenance source is required');
    }
    return ModelCatalogProvenance(
      source: source,
      observedAt: _optionalDateTime(json['observedAt']),
      expiresAt: _optionalDateTime(json['expiresAt']),
    );
  }
}

Map<String, dynamic> _asMap(Object value, String field) {
  if (value is! Map) {
    throw FormatException('Model catalog $field must be an object');
  }
  return Map<String, dynamic>.from(value);
}

int _requiredInt(Map<String, dynamic> json, String field) {
  final value = json[field];
  if (value is! num || value != value.toInt()) {
    throw FormatException('Model catalog $field must be an integer');
  }
  return value.toInt();
}

String? _optionalString(Object? value) {
  if (value == null) return null;
  if (value is! String) {
    throw const FormatException('Optional model catalog string has an invalid type');
  }
  return value;
}

bool? _optionalBool(Object? value) {
  if (value == null) return null;
  if (value is! bool) {
    throw const FormatException('Optional model catalog boolean has an invalid type');
  }
  return value;
}

DateTime? _optionalDateTime(Object? value) {
  if (value == null) return null;
  if (value is! String) {
    throw const FormatException('Optional model catalog timestamp must be a string');
  }
  return DateTime.tryParse(value) ??
      (throw const FormatException('Model catalog timestamp is invalid'));
}
