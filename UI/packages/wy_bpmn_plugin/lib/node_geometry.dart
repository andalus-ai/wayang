import 'dart:ui';

import 'bpmn.dart';

/// Returns the canvas footprint used by layout, selection and rendering.
Size bpmnNodeSize(BpmnElementType type) {
  if (type.isEvent || type.isGateway) return const Size(52, 52);
  return const Size(176, 78);
}
