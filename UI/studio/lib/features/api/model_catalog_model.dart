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
        contextTokens: catalogRequiredInt(json, 'contextTokens'),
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
      observedAt: catalogOptionalDateTime(json['observedAt']),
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

int catalogRequiredInt(Map<String, dynamic> json, String field) {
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

DateTime? catalogOptionalDateTime(Object? value) {
  if (value == null) return null;
  if (value is! String) {
    throw const FormatException('Optional model catalog timestamp must be a string');
  }
  return DateTime.tryParse(value) ??
      (throw const FormatException('Model catalog timestamp is invalid'));
}

int _requiredPageInt(Map<String, dynamic> json, String field) {
  return _requiredInt(json, field);
}
