import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../bpmn_repository.dart';

/// The BPMN plugin's persistence capability, supplied by its host application.
final bpmnRepositoryPortProvider = Provider<BpmnRepositoryPort>(
  (ref) => throw StateError(
    'BpmnRepositoryPort must be supplied by the host application.',
  ),
);
