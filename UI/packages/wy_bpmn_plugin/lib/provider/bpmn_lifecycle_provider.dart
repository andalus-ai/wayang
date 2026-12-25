import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../bpmn_lifecycle.dart';

/// The active host project used when creating or importing a process.
/// Hosts override this with their current project selection.
final bpmnActiveProjectIdProvider = Provider<String?>((ref) => null);

/// The host supplies process creation, import, duplication and rename.
final bpmnLifecyclePortProvider = Provider<BpmnLifecyclePort>(
  (ref) => throw StateError(
    'BpmnLifecyclePort must be supplied by the host application.',
  ),
);
