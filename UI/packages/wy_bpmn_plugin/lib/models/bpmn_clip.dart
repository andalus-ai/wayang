import '../bpmn.dart';

/// Nodes and internal flows copied from a diagram, ready to paste into this
/// or another process. It remains in memory only.
class BpmnClip {
  const BpmnClip(this.nodes, this.flows);

  final List<BpmnNode> nodes;
  final List<BpmnFlow> flows;

  bool get isEmpty => nodes.isEmpty;
}
