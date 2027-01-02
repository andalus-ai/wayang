import 'package:wy_bpmn_plugin/bpmn_openapi.dart';
import 'package:wy_bpmn_plugin/bpmn_soap.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

/// Studio transport adapter for OpenAPI specification discovery.
class StudioBpmnOpenApiDiscoveryAdapter implements BpmnOpenApiDiscoveryPort {
  const StudioBpmnOpenApiDiscoveryAdapter(this._repository);
  final WayangRepository _repository;

  @override
  Future<BpmnOpenApiDiscoveryResult> discover(
    Map<String, dynamic> request,
  ) async {
    try {
      final response = await _repository.describeConnector(request);
      return BpmnOpenApiDiscoveryResult.fromJson(response);
    } on WayangApiException catch (error) {
      throw BpmnOpenApiDiscoveryException(error.fullMessage);
    }
  }
}

/// Studio transport adapter for SOAP WSDL discovery.
class StudioBpmnSoapDiscoveryAdapter implements BpmnSoapDiscoveryPort {
  const StudioBpmnSoapDiscoveryAdapter(this._repository);
  final WayangRepository _repository;

  @override
  Future<BpmnSoapDiscoveryResult> discover(Map<String, dynamic> request) async {
    try {
      final response = await _repository.describeConnector(request);
      return BpmnSoapDiscoveryResult.fromJson(response);
    } on WayangApiException catch (error) {
      throw BpmnSoapDiscoveryException(error.fullMessage);
    }
  }
}
