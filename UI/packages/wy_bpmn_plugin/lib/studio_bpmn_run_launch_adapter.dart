import 'package:wy_bpmn_plugin/bpmn_run_launch.dart';

/// Studio adapter for the BPMN editor's run-launch capability.
class StudioBpmnRunLaunchAdapter implements BpmnRunLaunchPort {
  const StudioBpmnRunLaunchAdapter({
    required this.canStartRun,
    required void Function(String processId) onRequestStartRun,
  }) : _onRequestStartRun = onRequestStartRun;

  @override
  final bool canStartRun;

  final void Function(String processId) _onRequestStartRun;

  @override
  void requestStartRun(String processId) => _onRequestStartRun(processId);
}
