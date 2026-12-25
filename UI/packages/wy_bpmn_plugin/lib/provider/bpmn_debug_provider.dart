import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../bpmn_debug.dart';

/// Debug and draft-test-run operations supplied by the host application.
final bpmnDebugPortProvider = Provider<BpmnDebugPort>(
  (ref) => throw StateError(
    'BpmnDebugPort must be supplied by the host application.',
  ),
);
