import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';

class BpmnOpenApiOperation {
  const BpmnOpenApiOperation({
    required this.name,
    required this.description,
    required this.method,
    required this.path,
    required this.args,
    required this.required,
    this.inputSchema = const {},
  });

  factory BpmnOpenApiOperation.fromJson(Map<String, dynamic> json) {
    final schema = json['inputSchema'] is Map
        ? Map<String, dynamic>.from(json['inputSchema'] as Map)
        : <String, dynamic>{};
    final properties = schema['properties'] is Map
        ? Map<String, dynamic>.from(schema['properties'] as Map)
        : <String, dynamic>{};
    return BpmnOpenApiOperation(
      name: '${json['name']}',
      description: '${json['description'] ?? ''}',
      method: '${json['method'] ?? ''}'.toUpperCase(),
      path: '${json['path'] ?? ''}',
      args: properties.keys.toList(),
      required: [
        for (final item in (schema['required'] as List? ?? const [])) '$item',
      ],
      inputSchema: schema,
    );
  }

  final String name;
  final String description;
  final String method;
  final String path;
  final List<String> args;
  final List<String> required;
  final Map<String, dynamic> inputSchema;

  bool get changesData => method != 'GET' && method != 'HEAD';
}

class BpmnOpenApiDiscoveryResult {
  const BpmnOpenApiDiscoveryResult({
    required this.operations,
    this.title,
    this.warnings = const [],
  });

  final List<BpmnOpenApiOperation> operations;
  final String? title;
  final List<String> warnings;

  factory BpmnOpenApiDiscoveryResult.fromJson(Map<String, dynamic> json) =>
      BpmnOpenApiDiscoveryResult(
        operations: [
          for (final item in (json['operations'] as List? ?? const []))
            BpmnOpenApiOperation.fromJson(Map<String, dynamic>.from(item as Map)),
        ],
        title: json['title'] as String?,
        warnings: [for (final item in (json['warnings'] as List? ?? const [])) '$item'],
      );
}

abstract interface class BpmnOpenApiDiscoveryPort {
  Future<BpmnOpenApiDiscoveryResult> discover(Map<String, dynamic> request);
}

class BpmnOpenApiDiscoveryException implements Exception {
  const BpmnOpenApiDiscoveryException(this.message);
  final String message;
  @override
  String toString() => message;
}

final bpmnOpenApiDiscoveryPortProvider = Provider<BpmnOpenApiDiscoveryPort>(
  (ref) => throw StateError('BpmnOpenApiDiscoveryPort was not provided by the host'),
);

final bpmnOpenApiOperationsProvider =
    StateProvider.family<List<BpmnOpenApiOperation>?, String>((ref, nodeId) => null);

Map<String, dynamic>? bpmnOpenApiDiscoveryRequest(Map<String, dynamic> props) {
  final url = props['specUrl'];
  final spec = props['spec'];
  final config = <String, dynamic>{};
  if (url is String && url.trim().isNotEmpty) {
    config['specUrl'] = url.trim();
  } else if (spec is String && spec.trim().isNotEmpty) {
    config['spec'] = spec;
  } else {
    return null;
  }
  for (final key in ['methods', 'includeTags', 'excludeTags', 'includePaths', 'excludePaths']) {
    final value = props[key];
    if (value is List && value.isNotEmpty) config[key] = value;
  }
  return {'connector': 'openapi', 'config': config};
}

Map<String, dynamic> withBpmnOpenApiOperation(
  Map<String, dynamic> props,
  BpmnOpenApiOperation operation,
) {
  final out = {...props, 'operation': operation.name};
  if (operation.changesData && operation.method.isNotEmpty) {
    final methods = <String>[
      for (final method in (props['methods'] as List? ?? const ['GET', 'HEAD']))
        '$method'.toUpperCase(),
    ];
    if (!methods.contains(operation.method)) methods.add(operation.method);
    out['methods'] = methods;
  }
  return out;
}
