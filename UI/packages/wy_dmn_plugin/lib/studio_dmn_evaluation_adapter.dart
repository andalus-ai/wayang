import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_evaluation.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

/// Studio adapter that delegates evaluation to the Wayang decision endpoint.
class StudioDmnEvaluationAdapter implements DmnEvaluationPort {
  const StudioDmnEvaluationAdapter(this._repository);

  final WayangRepository _repository;

  @override
  Future<Map<String, dynamic>> evaluate(
    DmnDecisionTable table,
    Map<String, dynamic> inputs,
  ) async {
    try {
      return await _repository.testTable(table, inputs);
    } on WayangApiException catch (error) {
      throw DmnEvaluationException(error.fullMessage);
    }
  }
}
