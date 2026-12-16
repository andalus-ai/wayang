import 'package:wy_bpmn_plugin/bpmn_run_launch.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_run_launch_provider.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../features/runs/execute_run_provider.dart';
import '../../providers/navigation_provider.dart';
import '../../providers/run_provider.dart';

/// Studio adapter for the BPMN editor's run-launch capability.
class StudioBpmnRunLaunchAdapter implements BpmnRunLaunchPort {
  const StudioBpmnRunLaunchAdapter(this._ref);

  final Ref _ref;

  @override
  bool get canStartRun => _ref
      .read(executesProvider)
      .maybeWhen(data: (value) => value, orElse: () => false);

  @override
  void requestStartRun(String processId) {
    _ref.read(startRunRequestProvider.notifier).state = processId;
    _ref.read(selectedNavKeyProvider.notifier).state = 'runs';
  }
}
