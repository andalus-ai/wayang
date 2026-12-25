import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../dmn_evaluation.dart';

/// The host supplies the decision evaluation capability.
final dmnEvaluationPortProvider = Provider<DmnEvaluationPort>(
  (ref) => throw StateError(
    'DmnEvaluationPort must be supplied by the host application.',
  ),
);
