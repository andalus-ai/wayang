import 'package:flutter_riverpod/flutter_riverpod.dart';

class BpmnSoapOperation {
  const BpmnSoapOperation({
    required this.name,
    required this.soapAction,
    required this.style,
    required this.input,
  });

  factory BpmnSoapOperation.fromJson(Map<String, dynamic> json) =>
      BpmnSoapOperation(
        name: '${json['name']}',
        soapAction: '${json['soapAction'] ?? ''}',
        style: '${json['style'] ?? 'document'}',
        input: [for (final item in (json['input'] as List? ?? const [])) '$item'],
      );

  final String name;
  final String soapAction;
  final String style;
  final List<String> input;
}

class BpmnSoapDiscoveryResult {
  const BpmnSoapDiscoveryResult({required this.operations, this.endpoint});
  final List<BpmnSoapOperation> operations;
  final String? endpoint;

  factory BpmnSoapDiscoveryResult.fromJson(Map<String, dynamic> json) =>
      BpmnSoapDiscoveryResult(
        operations: [
          for (final item in (json['operations'] as List? ?? const []))
            BpmnSoapOperation.fromJson(Map<String, dynamic>.from(item as Map)),
        ],
        endpoint: json['endpoint'] as String?,
      );
}

abstract interface class BpmnSoapDiscoveryPort {
  Future<BpmnSoapDiscoveryResult> discover(Map<String, dynamic> request);
}

class BpmnSoapDiscoveryException implements Exception {
  const BpmnSoapDiscoveryException(this.message);
  final String message;
  @override
  String toString() => message;
}

final bpmnSoapDiscoveryPortProvider = Provider<BpmnSoapDiscoveryPort>(
  (ref) => throw StateError('BpmnSoapDiscoveryPort was not provided by the host'),
);

Map<String, dynamic>? bpmnSoapDiscoveryRequest(Map<String, dynamic> props) {
  final wsdl = props['wsdl'];
  if (wsdl is! String || wsdl.trim().isEmpty) return null;
  final config = <String, dynamic>{'wsdl': wsdl.trim()};
  for (final key in ['endpoint', 'port']) {
    final value = props[key];
    if (value is String && value.trim().isNotEmpty) config[key] = value.trim();
  }
  return {'connector': 'soap', 'config': config};
}

Map<String, dynamic> withBpmnSoapOperation(
  Map<String, dynamic> props,
  String name,
) {
  final allowed = <String>[
    for (final item in (props['allowedOperations'] as List? ?? const [])) '$item',
  ];
  if (!allowed.contains(name)) allowed.add(name);
  return {...props, 'operation': name, 'allowedOperations': allowed};
}
