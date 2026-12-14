import 'dmn.dart';

/// Executes an unpublished decision table against an input context.
///
/// The plugin owns this capability contract; a host supplies the engine/API
/// integration. The returned map is the engine's output context.
abstract interface class DmnEvaluationPort {
  Future<Map<String, dynamic>> evaluate(
    DmnDecisionTable table,
    Map<String, dynamic> inputs,
  );
}

/// Stable failure type for decision evaluation failures from a host adapter.
class DmnEvaluationException implements Exception {
  const DmnEvaluationException(this.message);

  final String message;

  @override
  String toString() => message;
}
