/// Host capability for starting a real BPMN process run from the editor.
///
/// The host owns execution availability, the start-run request handoff, and
/// navigation to its Runs experience. The BPMN plugin only supplies the
/// process identifier and does not depend on host providers or routes.
abstract interface class BpmnRunLaunchPort {
  bool get canStartRun;

  void requestStartRun(String processId);
}
