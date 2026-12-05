import 'surface_helper.dart';

/// What a button may do here: reload the surface, or open a screen inside Studio. Anything else is dropped to [SurfaceAction.none].
class SurfaceAction {
  const SurfaceAction._(this.kind,
      [this.route, this.runId, this.nodeId, this.outputs = const {}]);

  static const none = SurfaceAction._('none');
  static const refresh = SurfaceAction._('refresh');
  factory SurfaceAction.navigate(String route) =>
      SurfaceAction._('navigate', route);

  /// Completes a waiting human task of a run. Holds ids and plain outputs only, never a task token.
  factory SurfaceAction.completeTask(
          String runId, String nodeId, Map<String, dynamic> outputs) =>
      SurfaceAction._('task.complete', null, runId, nodeId, outputs);

  final String kind;
  final String? route;
  final String? runId;
  final String? nodeId;
  final Map<String, dynamic> outputs;

  static SurfaceAction parse(Object? json) {
    if (json is! Map) return none;
    switch (json['_type']) {
      case 'refresh':
        return refresh;
      case 'navigate':
        final r = json['route'];
        return r is String &&
                r.startsWith('/') &&
                !r.startsWith('//') &&
                r.length <= 200
            ? SurfaceAction.navigate(r)
            : none;
      case 'task.complete':
        final r = json['runId'], n = json['nodeId'], o = json['outputs'];
        if (r is! String ||
            n is! String ||
            !idPattern.hasMatch(r) ||
            !idPattern.hasMatch(n)) {
          return none;
        }
        final out = <String, dynamic>{};
        if (o is Map) {
          for (final e in o.entries.take(20)) {
            final k = '${e.key}', v = e.value;
            if (!idPattern.hasMatch(k)) continue;
            if (v is String) {
              out[k] = v.length > 200 ? v.substring(0, 200) : v;
            } else if (v is num || v is bool) {
              out[k] = v;
            }
          }
        }
        return SurfaceAction.completeTask(r, n, out);
      default:
        return none;
    }
  }
}
