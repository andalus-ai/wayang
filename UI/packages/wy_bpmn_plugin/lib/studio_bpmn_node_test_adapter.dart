import 'package:wy_bpmn_plugin/bpmn_node_test.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

/// Studio implementation of the BPMN plugin's node-test capability.
class StudioBpmnNodeTestAdapter implements BpmnNodeTestPort {
  const StudioBpmnNodeTestAdapter(this._repository);

  final WayangRepository _repository;

  @override
  Future<BpmnNodeTestResult> testNode(BpmnNodeTestRequest request) async {
    try {
      final response = await _repository.testConnector(request.toJson());
      return BpmnNodeTestResult(output: response['output']);
    } on WayangApiException catch (error) {
      throw BpmnNodeTestException(error.fullMessage);
    }
  }
}
