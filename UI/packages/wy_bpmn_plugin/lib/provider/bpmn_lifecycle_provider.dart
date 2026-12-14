import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../bpmn_lifecycle.dart';

/// The host supplies process creation, import, duplication and rename.
final bpmnLifecyclePortProvider = Provider<BpmnLifecyclePort>(
  (ref) => throw StateError(
    'BpmnLifecyclePort must be supplied by the host application.',
  ),
);
