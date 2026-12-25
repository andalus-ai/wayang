import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../bpmn_run_launch.dart';

/// Run-launch capability supplied by the host application.
final bpmnRunLaunchPortProvider = Provider<BpmnRunLaunchPort>(
  (ref) => throw StateError(
    'BpmnRunLaunchPort must be supplied by the host application.',
  ),
);
