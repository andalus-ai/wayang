import 'package:wy_studio_runs/runs/core/task_view.dart';
import 'surface_action.dart';

const int surfaceMaxDepth = 8;
const int surfaceMaxNodes = 300;
const int surfaceMaxText = 10000;

/// The waiting human task a `task.complete` action may complete, or null. The action must name the very run the surface was drawn from
/// ([surfaceRunId]), so a surface cannot reach another run's tasks, and the task must be one the viewer's own task list returned.
TaskView? taskForAction(
    SurfaceAction action, String surfaceRunId, Iterable<TaskView> tasks) {
  if (action.kind != 'task.complete' || action.runId != surfaceRunId) {
    return null;
  }
  for (final t in tasks) {
    if (t.kind == 'human' &&
        t.runId == surfaceRunId &&
        t.nodeId == action.nodeId) {
      return t;
    }
  }
  return null;
}

class Budget {
  int nodes = 0;
}

String short(Object? v) =>
    v is String ? (v.length > 200 ? v.substring(0, 200) : v) : '';
String text(Object? v) => v is String
    ? (v.length > surfaceMaxText ? v.substring(0, surfaceMaxText) : v)
    : '';

final RegExp idPattern = RegExp(r'^[A-Za-z0-9_.:-]{1,200}$');
